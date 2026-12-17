package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.model.TicketOutcome.Ticket;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapXml;
import com.odeysys.gds.galileo.GalileoSoap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static com.odeysys.gds.galileo.importpnr.GalileoImportPnrConnectorTest.ACCOUNT;
import static com.odeysys.gds.galileo.importpnr.GalileoImportPnrConnectorTest.fault;
import static com.odeysys.gds.galileo.importpnr.GalileoImportPnrConnectorTest.resource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The calls of one ticketing, in order, with what Galileo answers to each. */
class GalileoPnrTicketingTest {

    private static final String RECORD = resource("import-record.xml");
    /** After the stored fares were deleted. */
    private static final String WITHOUT_FARES = RECORD.replaceAll("(?s)<air:AirPricingInfo .*</air:AirPricingInfo>", "")
            .replace("Version=\"3\"", "Version=\"4\"");
    /** After the paid fare was stored: new keys, the paid total (2 x 120 + 90 + 15). */
    private static final String WITH_FARE = RECORD.replace("Version=\"3\"", "Version=\"5\"")
            .replace("Key=\"api", "Key=\"new").replace("USD12.00", "USD15.00");
    private static final String WITH_REMARKS = WITH_FARE.replace("Version=\"5\"", "Version=\"6\"");

    private final GalileoSoap soap = mock(GalileoSoap.class);
    private final GalileoUapi uapi = new GalileoUapi(soap);
    private final GalileoImportPnrConnector connector = new GalileoImportPnrConnector(uapi,
            new GalileoPnrTicketing(uapi, 0), JsonMapper.builder().build());
    private final Deque<Object> answers = new ArrayDeque<>();
    private final List<String> requests = new ArrayList<>();
    private TicketOrder order;

    @BeforeEach
    void setUp() {
        when(soap.post(any(), any(), any())).thenAnswer(call -> {
            requests.add(call.getArgument(2));
            Object answer = answers.removeFirst();
            if (answer instanceof RuntimeException e) {
                throw e;
            }
            return answer instanceof byte[] bytes ? bytes : ((String) answer).getBytes();
        });
        answers.add(RECORD);
        answers.add(resource("price.xml"));
        ImportedPnr pnr = ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABC123")).pnr();
        Pricing.Priced priced = (Pricing.Priced) connector.price(ACCOUNT, pnr, new PriceRequest("EGP",
                new BigDecimal("50"), null));
        order = new TicketOrder(pnr, priced.state(), new Remarks("ODY-BR-F1", "AGN1", "Best & Co", "0100"));
        requests.clear();
    }

    private TicketOutcome issue(Object... galileo) {
        answers.clear();
        answers.addAll(List.of(galileo));
        requests.clear();
        return connector.issue(ACCOUNT, order);
    }

    private TicketOutcome ticketing(Object answer) {
        return issue(RECORD, WITHOUT_FARES, WITH_FARE, WITH_REMARKS, answer);
    }

    private static String tickets(String body) {
        return "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body><air:AirTicketingRsp "
                + "xmlns:air=\"http://www.travelport.com/schema/air_v44_0\" xmlns:c=\"http://www.travelport.com/schema/"
                + "common_v44_0\">" + body + "</air:AirTicketingRsp></S:Body></S:Envelope>";
    }

    private static String etr(String key, String first, String number) {
        return "<air:ETR><c:BookingTraveler Key=\"" + key + "\"><c:BookingTravelerName First=\"" + first
                + "\" Last=\"DOE\"/></c:BookingTraveler><air:Ticket TicketNumber=\"" + number + "\"/></air:ETR>";
    }

    private static final String ALL_TICKETS = etr("trv4", "BABY MSTR", "0774") + etr("x", "JOHN MR", "0771")
            + etr("trv2", "JANE MRS", "0772") + etr("y", "TIM MSTR", "0773");

    @Test
    void replacesTheFareAddsRemarksAndTicketsOnce() {
        TicketOutcome outcome = ticketing(tickets("<c:ResponseMessage Type=\"Info\">Ticket issued</c:ResponseMessage>"
                + ALL_TICKETS));

        // By traveler key, else by name.
        assertThat(outcome).isEqualTo(TicketOutcome.booked(null, null, null, List.of(new Ticket(4, "0774", "MS"),
                new Ticket(1, "0771", "MS"), new Ticket(2, "0772", "MS"), new Ticket(3, "0773", "MS"))));
        assertThat(requests).hasSize(5).allMatch(xml -> SoapXml.parse(xml.getBytes()).isPresent());
        assertThat(requests.get(0)).contains("UniversalRecordImportReq");
        assertThat(requests.get(1)).contains("Version=\"3\"", "UniversalLocatorCode=\"UR1234\"",
                "<com:ContinuityCheckOverride Key=\"C1\">2<", "<univ:AirDelete ReservationLocatorCode=\"AR9999\" "
                        + "Element=\"AirPricingInfo\" Key=\"api1\" BookingTravelerRef=\"trv1\"/>", "Key=\"api2\"",
                "Key=\"api3\"");
        assertThat(requests.get(2)).contains("Version=\"4\"", "<univ:AirAdd ReservationLocatorCode=\"AR9999\">",
                "TotalPrice=\"USD120.00\"", "<air:Brand Key=\"pf1\" BrandID=\"77\" Carrier=\"MS\" BrandTier=\"0002\"/>",
                "<air:BookingInfo BookingCode=\"L\" CabinClass=\"Economy\" FareInfoRef=\"pf2\" SegmentRef=\"seg3\"/>",
                "<air:PassengerType BookingTravelerRef=\"trv2\" Code=\"ADT\"/>",
                "<air:PassengerType BookingTravelerRef=\"trv3\" Code=\"CNN\" Age=\"8\"/>",
                "<air:PassengerType BookingTravelerRef=\"trv4\" Code=\"INF\" Age=\"1\"/>").doesNotContain("cheap");
        assertThat(requests.get(3)).contains("Version=\"5\"", "Agency Name -Best and Co (AGN1)",
                "Contact No. - 0100", "ONLINE BOOKING REF NO - ODY-BR-F1");
        assertThat(requests.get(4)).contains("<air:AirTicketingReq ", "ReturnInfoOnFail=\"true\"",
                "<air:AirReservationLocatorCode>AR9999<", "<air:AirPricingInfoRef Key=\"new1\"/>"
                        + "<air:AirPricingInfoRef Key=\"new2\"/><air:AirPricingInfoRef Key=\"new3\"/>",
                "Type=\"Cash\"").doesNotContain("Commission");
    }

    @Test
    void aRecordWithoutStoredFaresSkipsTheDeletion() {
        assertThat(issue(WITHOUT_FARES, WITH_FARE, WITH_REMARKS, tickets(ALL_TICKETS)).booked()).isTrue();
        assertThat(requests).noneMatch(xml -> xml.contains("AirDelete"));
    }

    @Test
    void aPnrThatChangedSinceIsNotTouched() {
        assertFailed(issue(RECORD.replace("ClassOfService=\"L\"", "ClassOfService=\"Y\"")),
                GalileoPnrTicketing.MSG_CHANGED, 1);
        assertFailed(issue(RECORD.replace("First=\"JOHN\"", "First=\"JIM\"")), GalileoPnrTicketing.MSG_CHANGED, 1);
        assertFailed(issue(RECORD.replaceFirst("Status=\"HK\"", "Status=\"UN\"")),
                GalileoPnrTicketing.MSG_NOT_CONFIRMED, 1);
        assertFailed(issue(RECORD.replace("</air:AirReservation>", "<air:DocumentInfo><air:TicketInfo "
                + "AirPricingInfoRef=\"api1\"/></air:DocumentInfo></air:AirReservation>")),
                GalileoPnrTicketing.MSG_TICKETED, 1);
    }

    @Test
    void anyProblemBeforeTheTicketRequestStopsWithoutATicket() {
        assertFailed(issue(RECORD, fault("3539 UR Modify Service Error")), "3539 UR Modify Service Error", 2);
        assertFailed(issue(RECORD, new ResourceAccessException("t", new SocketTimeoutException("Read timed out"))),
                null, 2);
        String changed = "<air:AirSolutionChangedInfo ReasonCode=\"Price\"/></SOAP:Body>";
        assertFailed(issue(RECORD, WITHOUT_FARES, WITH_FARE.replace("</SOAP:Body>",
                changed.replace("air:", ""))), GalileoPnrTicketing.MSG_PRICE, 3);
        // Galileo stored another price than the one being paid.
        assertFailed(issue(RECORD, WITHOUT_FARES, WITH_FARE.replace("USD90.00", "USD95.00")),
                GalileoPnrTicketing.MSG_PRICE, 3);
        assertFailed(issue(RECORD, WITHOUT_FARES, WITH_FARE.replaceFirst("PricingMethod=\"Guaranteed\"",
                "PricingMethod=\"NotGuaranteed\"")), GalileoPnrTicketing.MSG_NOT_GUARANTEED, 3);
    }

    private void assertFailed(TicketOutcome outcome, String message, int calls) {
        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.FAILED);
        if (message != null) {
            assertThat(outcome.message()).isEqualTo(message);
        }
        assertThat(requests).hasSize(calls).noneMatch(xml -> xml.contains("AirTicketingReq"));
    }

    @Test
    void aClearRefusalOfTheTicketIsAFailure() {
        assertThat(ticketing(tickets("<air:TicketFailureInfo Code=\"1\" Message=\"FARE NOT TICKETABLE\"/>")))
                .isEqualTo(TicketOutcome.failed("AirTicketing", "FARE NOT TICKETABLE"));
        assertThat(ticketing(fault("INVALID FORM OF PAYMENT")).status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(ticketing(new ResourceAccessException("c", new ConnectException("refused"))).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(ticketing(new HttpClientErrorException(HttpStatus.UNAUTHORIZED)).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void anythingElseAfterTheTicketRequestIsUnknownAndNeverRepeated() {
        for (Object answer : List.of(new ResourceAccessException("t", new SocketTimeoutException("Read timed out")),
                new HttpServerErrorException(HttpStatus.GATEWAY_TIMEOUT), new HttpServerErrorException(
                        HttpStatus.INTERNAL_SERVER_ERROR), "not xml", fault("HOST TIMEOUT"), tickets(""),
                tickets("<c:ResponseMessage Type=\"Info\">Ticket issued</c:ResponseMessage>"),
                tickets("<air:TicketFailureInfo Message=\"x\"/><c:ResponseMessage Type=\"Error\">Host error during "
                        + "ticket retrieve.</c:ResponseMessage>"))) {
            assertThat(ticketing(answer).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
            assertThat(requests).hasSize(5);
        }
        // Tickets for some passengers only: the numbers must not be lost.
        TicketOutcome partly = ticketing(tickets(etr("trv1", "JOHN MR", "0771")
                + "<air:TicketFailureInfo Message=\"FAILED\"/>"));
        assertThat(partly.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(partly.message()).contains("0771", "FAILED");
    }
}
