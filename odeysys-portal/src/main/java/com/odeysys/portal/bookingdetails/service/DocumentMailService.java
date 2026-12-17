package com.odeysys.portal.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.Contact;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.DocumentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.messaging.client.NdcMessagingClient.Attachment;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.otp.service.ContactFormats;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.file.service.FileStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * E-mails the documents of an order: port of legacy {@code BookingDetailsServiceImpl.sendMail},
 * {@code sendMailVoucher} and {@code sendMailFinancialDoc}. Only files of the agency's own order are attached, taken
 * from the order's rows, never from a path in the request. A mail is sent once, never retried.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentMailService {

    static final String SENT = "Email Sent Successfully";
    static final String NOT_SENT = "Mail not sent";
    static final String ARCHIVED = "Attached File is Archived please message admin.";
    static final String NO_DOCUMENT = "Please select at least one document.";
    static final String RECIPIENT_IN_CC = "The recipient email cannot also be included in CC.";
    static final String FINANCIAL = "Financial documents cannot be sent by e-mail.";
    static final String INVALID_ADDRESS = "Invalid email address";
    private static final String E_TICKETS = "/fstore/FlightETicket/";
    private static final int OK = 200;
    private static final int REFUSED = 401;

    private final BookingDetailsRepository bookings;
    private final BookingConfirmationRepository contacts;
    private final FileStore files;
    private final MailService mail;
    private final PortalProperties properties;

    /** Legacy {@code BookingDetailsSendMailRequestDto}; {@code contentId} is not needed, the order id is checked. */
    public record DocumentMail(String orderId, Integer contentId, String receiver, String ccEmailId,
                               List<Integer> docSeqIds) {}

    /**
     * Legacy {@code BookingDetailsSendVoucherMailRequestDto}.
     *
     * @param voucherId the booking reference; {@code issuedOn} is not needed, the booking knows its date
     */
    public record VoucherMail(String orderId, String receiver, String ccEmailId, String voucherId, String issuedOn) {}

    /** The documents uploaded to the order. */
    public ActionResponse sendDocuments(PortalSessionUser user, DocumentMail request) {
        AgentOrderRow order = ownOrder(user, request.orderId());
        Set<Integer> chosen = new HashSet<>(request.docSeqIds() == null ? List.of() : request.docSeqIds());
        List<DocumentRow> documents = bookings.documents(order.id()).stream()
                .filter(d -> d.docSeq() != null && chosen.contains(d.docSeq())).toList();
        if (documents.isEmpty()) {
            return refused(NO_DOCUMENT);
        }
        List<Attachment> attachments = new ArrayList<>();
        for (DocumentRow document : documents) {
            Optional<Attachment> file = attachment(document.documentPath());
            if (file.isEmpty()) {
                return refused(ARCHIVED);
            }
            attachments.add(file.get());
        }
        String agency = bookings.organizationName(order.agencyId()).orElse(order.agencyId());
        return send(user, order, "mail/emailAttachmentTemplate.html", "Uploaded Document for Order #",
                "Please find attachment uploaded documents  for order # ", "Agency Name:" + agency,
                request.receiver(), request.ccEmailId(), attachments);
    }

    /** The e-ticket PDF of one booking of the order. */
    public ActionResponse sendVoucher(PortalSessionUser user, VoucherMail request) {
        List<String> cc = addresses(request.ccEmailId());
        if (request.receiver() != null && cc.stream().anyMatch(a -> a.equalsIgnoreCase(request.receiver().trim()))) {
            throw new LegacyErrorModelException(400, RECIPIENT_IN_CC);
        }
        AgentOrderRow order = ownOrder(user, request.orderId());
        FlightBookRow book = bookings.flightBooks(order.orderId()).stream()
                .filter(b -> b.bookingRefNo() != null && b.bookingRefNo().equals(request.voucherId())).findFirst()
                .orElseThrow(LegacyErrorModelException::unauthorized);
        String file = book.bookingRefNo() + ".pdf";
        Optional<Attachment> ticket = book.creationTime() == null ? Optional.empty()
                : attachment(E_TICKETS + book.creationTime().toLocalDateTime()
                        .format(DateTimeFormatter.ofPattern("yyyy/MM/")) + file);
        if (ticket.isEmpty()) {
            ticket = attachment(E_TICKETS + file);
        }
        if (ticket.isEmpty()) {
            return refused(ARCHIVED);
        }
        return send(user, order, "mail/emailTemplateForVouchers.html", "Issued Voucher for order #",
                "Please find attached issued vouchers for order #", "", request.receiver(), request.ccEmailId(),
                List.of(ticket.get()));
    }

    /**
     * Legacy could never send one: it expected "reference_url" documents, the request carries numbers, so every call
     * ended as a refusal (and the frontend button is commented out). The refusal is kept, now with a message; the
     * mail without attachment legacy sent for an empty list is not.
     */
    public ActionResponse sendFinancialDocuments(PortalSessionUser user, DocumentMail request) {
        ownOrder(user, request.orderId());
        return refused(FINANCIAL);
    }

    @SuppressWarnings("java:S107")
    private ActionResponse send(PortalSessionUser user, AgentOrderRow order, String template, String subject,
                                String text, String accountName, String receiver, String ccEmailId,
                                List<Attachment> attachments) {
        List<String> to = addresses(receiver);
        List<String> cc = addresses(ccEmailId).stream().filter(a -> !to.contains(a)).toList();
        if (to.isEmpty() || !to.stream().allMatch(ContactFormats::isValidEmail)
                || !cc.stream().allMatch(ContactFormats::isValidEmail)) {
            return refused(INVALID_ADDRESS);
        }
        Contact contact = contacts.contact(order.agencyId()).orElse(new Contact("", ""));
        String html = mail.render(template, values(text + order.orderId(), accountName, contact));
        boolean sent = mail.sendHtml(subject + order.orderId(), html, to, cc, attachments);
        log.info("[DocumentMailService][send] order={} user={} files={} sent={}", order.orderId(), user.getUserId(),
                attachments.size(), sent);
        return sent ? ActionResponse.of(OK, SENT, false) : refused(NOT_SENT);
    }

    private Map<String, String> values(String text, String accountName, Contact contact) {
        LocalDate today = LocalDate.now();
        String images = properties.assetBaseUrl() + "/static/images/";
        Map<String, String> values = new HashMap<>();
        values.put("xxxCreationDate", today.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxxCreationDay", today.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxyearxx", String.valueOf(today.getYear()));
        values.put("xxxAccountName", HtmlUtils.htmlEscape(accountName));
        values.put("xxxContactPersonName", "Valued Customer");
        values.put("xxxBodyMsg", HtmlUtils.htmlEscape(text));
        values.put("xxxContactNo", HtmlUtils.htmlEscape(contact.phone()));
        values.put("xxxContactMail", HtmlUtils.htmlEscape(contact.email()));
        values.put("xxphonexx", HtmlUtils.htmlEscape(contact.phone()));
        values.put("xxmailxx", HtmlUtils.htmlEscape(contact.email()));
        values.put("xxxDashboardLogoImg", images + "dashboard_logo.jpg");
        values.put("xxxMailImg", images + "mail.png");
        values.put("xxxPhoneImg", images + "phn.png");
        return values;
    }

    private AgentOrderRow ownOrder(PortalSessionUser user, String orderId) {
        AgentOrderRow order = orderId == null || orderId.isBlank() ? null
                : bookings.agentOrder(orderId.trim()).orElse(null);
        if (order == null || order.agencyId() == null || !order.agencyId().equals(user.getAgencyCode())) {
            log.warn("[DocumentMailService][ownOrder] user={} refused order={}", user.getUserId(), orderId);
            throw LegacyErrorModelException.unauthorized();
        }
        return order;
    }

    private Optional<Attachment> attachment(String path) {
        return files.find(path).map(file -> {
            try {
                return new Attachment(file.path().getFileName().toString(), Files.readAllBytes(file.path()));
            } catch (IOException e) {
                log.warn("[DocumentMailService][attachment] {} not read: {}", path, e.getMessage());
                return null;
            }
        });
    }

    private static List<String> addresses(String list) {
        return list == null ? List.of() : Arrays.stream(list.split(",")).map(String::trim).filter(a -> !a.isEmpty())
                .distinct().toList();
    }

    private static ActionResponse refused(String message) {
        return ActionResponse.of(REFUSED, message, true);
    }
}
