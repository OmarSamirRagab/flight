package com.odeysys.portal.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.Contact;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.DocumentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.messaging.client.NdcMessagingClient;
import com.odeysys.common.messaging.repository.MailNotificationRepository;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.common.file.FileMetadataRepository;
import com.odeysys.common.file.FileLocations;
import com.odeysys.common.file.FileStore;
import com.odeysys.portal.bookingdetails.service.DocumentMailService.DocumentMail;
import com.odeysys.portal.bookingdetails.service.DocumentMailService.VoucherMail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DocumentMailServiceTest {

    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).agencyCode("AGN1").build();

    @TempDir
    private Path root;

    private final BookingDetailsRepository bookings = mock(BookingDetailsRepository.class);
    private final BookingConfirmationRepository contacts = mock(BookingConfirmationRepository.class);
    private final NdcMessagingClient messaging = mock(NdcMessagingClient.class);
    private DocumentMailService service;

    @BeforeEach
    void setUp() throws IOException {
        PortalProperties properties = new PortalProperties("", "https://portal.example", null,
                new PortalProperties.Files(root.toString(), null, null));
        service = new DocumentMailService(bookings, contacts, new FileStore(new FileLocations(root.toString(), null, null),
                mock(FileMetadataRepository.class)), new MailService(messaging, mock(MailNotificationRepository.class)),
                properties);
        file("fstore/uploads/a.pdf");
        when(messaging.sendMail(any())).thenReturn(new NdcMessagingClient.Result(true, null));
        when(bookings.agentOrder("ORD1")).thenReturn(Optional.of(new AgentOrderRow(9, "ORD1", "AGN1", "BR1", 1, "EGP",
                null, 2, 0, 0, null)));
        when(bookings.organizationName("AGN1")).thenReturn(Optional.of("A & B"));
        when(contacts.contact("AGN1")).thenReturn(Optional.of(new Contact("0100", "a@agency.example")));
        when(bookings.documents(9)).thenReturn(List.of(new DocumentRow(1, "/fstore/uploads/a.pdf", "a.pdf", null),
                new DocumentRow(2, "/fstore/uploads/gone.pdf", "gone.pdf", null),
                new DocumentRow(3, "/fstore/../secret.txt", "secret.txt", null)));
        when(bookings.flightBooks("ORD1")).thenReturn(List.of(new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI",
                "DXB", 1, 1, 2, 0, "EGP", null, Timestamp.valueOf("2026-11-05 10:00:00"), 7, "NDCGal", false, null)));
    }

    @Test
    void sendsTheChosenDocuments() {
        ActionResponse answer = service.sendDocuments(USER, documents("ORD1", 1));

        assertThat(answer).isEqualTo(ActionResponse.of(200, "Email Sent Successfully", false));
        NdcMessagingClient.MailRequest mail = sent();
        assertThat(mail.subject()).isEqualTo("Uploaded Document for Order #ORD1");
        assertThat(mail.recipients()).containsExactly("to@x.com");
        assertThat(mail.ccs()).containsExactly("cc@x.com");
        assertThat(mail.body()).contains("Agency Name:A &amp; B", "0100", "a@agency.example",
                "https://portal.example/static/images/mail.png").doesNotContain("xxx", "xxyearxx");
        JsonNode file = JsonMapper.builder().build().valueToTree(mail).get("attachmentFiles").get(0);
        assertThat(file.get("attachmentNameWithExstention").asString()).isEqualTo("a.pdf");
        assertThat(file.get("attachmentBase64").asString()).isEqualTo("UERG");
    }

    @Test
    void aMissingFileOrOneOutsideTheStoreSendsNothing() {
        assertThat(service.sendDocuments(USER, documents("ORD1", 1, 2)).message())
                .isEqualTo(DocumentMailService.ARCHIVED);
        assertThat(service.sendDocuments(USER, documents("ORD1", 3)).message())
                .isEqualTo(DocumentMailService.ARCHIVED);
        assertThat(service.sendDocuments(USER, documents("ORD1", 99)))
                .isEqualTo(ActionResponse.of(401, DocumentMailService.NO_DOCUMENT, true));
        verifyNoInteractions(messaging);
    }

    @Test
    void aRefusedMailIsReported() {
        when(messaging.sendMail(any())).thenReturn(new NdcMessagingClient.Result(false, "no"));
        assertThat(service.sendDocuments(USER, documents("ORD1", 1)))
                .isEqualTo(ActionResponse.of(401, "Mail not sent", true));
        assertThat(service.sendDocuments(USER, new DocumentMail("ORD1", 9, "nobody", null, List.of(1))).message())
                .isEqualTo(DocumentMailService.INVALID_ADDRESS);
    }

    @Test
    void voucherFromTheMonthFolderElseTheOldOne() throws IOException {
        assertThat(service.sendVoucher(USER, voucher("BR-1", null)).message()).isEqualTo(DocumentMailService.ARCHIVED);
        file("fstore/FlightETicket/BR-1.pdf");
        assertThat(service.sendVoucher(USER, voucher("BR-1", null)).status()).isEqualTo(200);
        assertThat(sent().body()).doesNotContain("xxmailxx", "xxphonexx", "xxxBodyMsg");
        Files.delete(root.resolve("fstore/FlightETicket/BR-1.pdf"));
        file("fstore/FlightETicket/2026/11/BR-1.pdf");
        assertThat(service.sendVoucher(USER, voucher("BR-1", null)).status()).isEqualTo(200);
    }

    @Test
    void voucherChecks() {
        assertThatThrownBy(() -> service.sendVoucher(USER, voucher("BR-1", "x@y.com, TO@x.com")))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo("The recipient email cannot also be included in CC.");
                });
        assertThatThrownBy(() -> service.sendVoucher(USER, voucher("BR-2", null)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
    }

    @Test
    void onlyTheOwnAgencysOrders() {
        PortalSessionUser other = PortalSessionUser.builder().userId(8).agencyCode("AGN2").build();
        assertThatThrownBy(() -> service.sendDocuments(other, documents("ORD1", 1)))
                .isInstanceOf(LegacyErrorModelException.class);
        assertThatThrownBy(() -> service.sendFinancialDocuments(USER, documents("NONE", 1)))
                .isInstanceOf(LegacyErrorModelException.class);
        verifyNoInteractions(messaging);
    }

    @Test
    void financialDocumentsAreAlwaysRefused() {
        assertThat(service.sendFinancialDocuments(USER, documents("ORD1", 1)))
                .isEqualTo(ActionResponse.of(401, DocumentMailService.FINANCIAL, true));
        verifyNoInteractions(messaging);
    }

    private NdcMessagingClient.MailRequest sent() {
        ArgumentCaptor<NdcMessagingClient.MailRequest> mail =
                ArgumentCaptor.forClass(NdcMessagingClient.MailRequest.class);
        verify(messaging).sendMail(mail.capture());
        return mail.getValue();
    }

    private static DocumentMail documents(String orderId, Integer... ids) {
        return new DocumentMail(orderId, 1, "to@x.com", "cc@x.com,to@x.com", List.of(ids));
    }

    private static VoucherMail voucher(String ref, String cc) {
        return new VoucherMail("ORD1", "to@x.com", cc, ref, "2026-11-05");
    }

    private void file(String path) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "PDF");
    }
}
