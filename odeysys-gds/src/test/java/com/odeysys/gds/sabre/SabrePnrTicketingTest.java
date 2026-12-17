package com.odeysys.gds.sabre;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.model.TicketOutcome.Ticket;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;

import static com.odeysys.gds.sabre.SabreServer.ACCOUNT;
import static com.odeysys.gds.sabre.SabreServer.done;
import static com.odeysys.gds.sabre.SabreServer.envelope;
import static com.odeysys.gds.sabre.SabreServer.fault;
import static com.odeysys.gds.sabre.SabreServer.refused;
import static com.odeysys.gds.sabre.SabreServer.resource;
import static com.odeysys.gds.sabre.SabreServer.result;
import static org.assertj.core.api.Assertions.assertThat;

/** The calls of one ticketing, in order, with what Sabre answers to each. */
class SabrePnrTicketingTest {

    private static final String RECORD = resource("reservation.xml");
    private static final String STL = "xmlns:s=\"http://services.sabre.com/STL_Payload/v02_01\"";
    private static final String BOOKED = envelope("<EnhancedAirBookRS xmlns=\"http://services.sabre.com/sp/eab/v3_10\""
            + "><s:ApplicationResults " + STL + " status=\"Complete\"><s:Success/></s:ApplicationResults>"
            + "<OTA_AirPriceRS><PriceComparison AmountSpecified=\"345.00\" AmountReturned=\"345\"/></OTA_AirPriceRS>"
            + "<TravelItineraryReadRS><TravelItinerary><ItineraryInfo><ItineraryPricing>"
            + quote("1", "H", "ADT") + quote("3", "A", "ADT") + quote("4", "A", "C08") + quote("5", "A", "INF")
            + "</ItineraryPricing><ReservationItems><Item RPH=\"1\"><FlightSegment Status=\"HK\"/></Item>"
            + "</ReservationItems></ItineraryInfo></TravelItinerary></TravelItineraryReadRS></EnhancedAirBookRS>");
    private static final String ALL_TICKETS = summary("JANE MRS", "0771") + summary("JOHNMR", "0772")
            + summary("TIM MSTR", "0773") + summary("BABY MSTR", "0774");
    private static final RuntimeException TIMEOUT =
            new ResourceAccessException("t", new SocketTimeoutException("Read timed out"));

    private final SabreServer server = new SabreServer();
    private final SabreImportPnrConnector connector = SabreImportPnrConnectorTest.connector(server);
    private TicketOrder order;

    private static String quote(String rph, String status, String type) {
        return "<PriceQuote><PricedItinerary RPH=\"" + rph + "\" StatusCode=\"" + status + "\"><AirItineraryPricingInfo>"
                + "<PassengerTypeQuantity Code=\"" + type + "\"/></AirItineraryPricingInfo></PricedItinerary></PriceQuote>";
    }

    private static String summary(String first, String number) {
        return "<Summary committed=\"true\"><DocumentType>TKT</DocumentType><FirstName>" + first + "</FirstName>"
                + "<LastName>DOE</LastName><DocumentNumber>" + number + "</DocumentNumber></Summary>";
    }

    private static String ticketed(String status, String body) {
        return envelope("<AirTicketRS xmlns=\"http://services.sabre.com/sp/air/ticket/v1_2_1\"><s:ApplicationResults "
                + STL + " status=\"" + status + "\">" + (status.equals("Complete") ? "<s:Success/>" : "<s:Error type=\""
                + "BusinessLogic\"><s:SystemSpecificResults><s:Message>NO TICKET</s:Message></s:SystemSpecificResults>"
                + "</s:Error>") + "</s:ApplicationResults>" + body + "</AirTicketRS>");
    }

    @BeforeEach
    void setUp() {
        server.reset(RECORD, RECORD, resource("price.xml"));
        ImportedPnr pnr = ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABCDEF")).pnr();
        Pricing.Priced priced = (Pricing.Priced) connector.price(ACCOUNT, pnr, new PriceRequest("EGP",
                new BigDecimal("50"), null));
        order = new TicketOrder(pnr, priced.state(), new Remarks("ODY-BR-F1", "AGN1", "Best & Co", "+20-100"));
    }

    @AfterEach
    void everySessionIsClosed() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    private TicketOutcome issue(Object... sabre) {
        server.reset(sabre);
        return connector.issue(ACCOUNT, order);
    }

    private TicketOutcome ticketing(Object answer) {
        return issue(RECORD, done("DeletePriceQuoteRS"), done("ARUNK_RS"), done("AddRemarkRS"), BOOKED,
                done("EndTransactionRS"), answer);
    }

    @Test
    void replacesTheQuotesKeepsThemAndTicketsOnce() {
        TicketOutcome outcome = ticketing(ticketed("Complete", ALL_TICKETS));

        assertThat(outcome).isEqualTo(TicketOutcome.booked(null, null, null, List.of(new Ticket(1, "0771", "MS"),
                new Ticket(2, "0772", "MS"), new Ticket(3, "0773", "MS"), new Ticket(4, "0774", "MS"))));
        assertThat(server.opened).isEqualTo(1);
        List<String> requests = server.requests;
        assertThat(requests).hasSize(7).allMatch(xml -> SoapXml.parse(xml.getBytes()).isPresent());
        assertThat(requests.get(0)).contains("<Locator>ABCDEF</Locator>");
        assertThat(requests.get(1)).contains("<ns:Record Number=\"1\"/><ns:Record Number=\"2\"/>");
        assertThat(requests.get(2)).contains("ARUNK_RQ");
        assertThat(requests.get(3)).contains("Best and Co CUST-AGN1", "Agency Contact No  20100",
                "BOOKING REF NO  ODY-BR-F1");
        assertThat(requests.get(4)).contains("<PriceComparison AmountSpecified=\"345.00\"/>",
                "<PriceRequestInformation Retain=\"true\">", "<Commission Percent=\"0.0\"/>",
                "<NameSelect NameNumber=\"04.01\"/>", "<PassengerType Code=\"CNN\" Quantity=\"1\"/>",
                "<UniqueID ID=\"ABCDEF\"/>").doesNotContain("<Account>");
        assertThat(requests.get(5)).contains("<ns:EndTransaction Ind=\"true\"/>");
        assertThat(requests.get(6)).contains("<Hardcopy LNIATA=\"L1\"/><Ticket CountryCode=\"EG\"/>",
                "<Itinerary ID=\"ABCDEF\"/>", "<BasicFOP Type=\"CA\"/>", "<Record Number=\"3\"/><Record Number=\"4\"/>"
                        + "<Record Number=\"5\"/>", "<GhostTicketCheck");
    }

    @Test
    void aPnrThatChangedSinceIsNotTouched() {
        assertFailed(issue(RECORD.replace("<r:ClassOfService>L", "<r:ClassOfService>Y")),
                SabrePnrTicketing.MSG_CHANGED, 1);
        assertFailed(issue(RECORD.replace("JOHNMR", "JIMMR")), SabrePnrTicketing.MSG_CHANGED, 1);
        assertFailed(issue(RECORD.replaceFirst("<r:ActionCode>HK", "<r:ActionCode>UN")),
                SabrePnrTicketing.MSG_NOT_CONFIRMED, 1);
        assertFailed(issue(RECORD.replace("<r:FutureTicketing/>", "<r:TicketDetails><r:TransactionIndicator>TE"
                + "</r:TransactionIndicator><r:TicketNumber>1</r:TicketNumber></r:TicketDetails>")),
                SabrePnrTicketing.MSG_TICKETED, 1);
    }

    @Test
    void anyProblemBeforeTheTicketRequestStopsWithoutATicket() {
        assertFailed(issue(RECORD, refused("DeletePriceQuoteRS", "PQ LOCKED")), "PQ LOCKED", 2);
        assertFailed(issue(RECORD, done("D"), done("A"), done("R"), BOOKED.replace("AmountReturned=\"345\"",
                "AmountReturned=\"350\"")), SabrePnrTicketing.MSG_PRICE, 5);
        assertFailed(issue(RECORD, done("D"), done("A"), done("R"), BOOKED.replace(quote("5", "A", "INF"), "")),
                SabrePnrTicketing.MSG_NO_QUOTE, 5);
        assertFailed(issue(RECORD, done("D"), done("A"), done("R"), BOOKED.replace("Status=\"HK\"",
                "Status=\"UC\"")), SabrePnrTicketing.MSG_NOT_CONFIRMED, 5);
        assertFailed(issue(RECORD, done("D"), done("A"), done("R"), TIMEOUT), null, 5);
        assertFailed(issue(RECORD, done("D"), done("A"), done("R"), BOOKED, TIMEOUT), null, 6);
        // Remarks that are refused do not stop the ticket, as legacy.
        assertThat(issue(RECORD, done("D"), done("A"), refused("AddRemarkRS", "x"), BOOKED, done("E"),
                ticketed("Complete", ALL_TICKETS)).booked()).isTrue();
    }

    private void assertFailed(TicketOutcome outcome, String message, int calls) {
        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.FAILED);
        if (message != null) {
            assertThat(outcome.message()).isEqualTo(message);
        }
        assertThat(server.requests).hasSize(calls).noneMatch(xml -> xml.contains("AirTicketRQ"));
    }

    @Test
    void aClearRefusalOfTheTicketIsAFailure() {
        assertThat(ticketing(ticketed("NotProcessed", ""))).isEqualTo(TicketOutcome.failed("AirTicket", "NO TICKET"));
        assertThat(ticketing(fault("soap-env:Client.InvalidRequest", "BAD FOP")).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(ticketing(new ResourceAccessException("c", new ConnectException("refused"))).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(ticketing(new HttpClientErrorException(HttpStatus.UNAUTHORIZED)).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void anythingElseAfterTheTicketRequestIsUnknownAndNeverRepeated() {
        for (Object answer : List.of(TIMEOUT, new HttpServerErrorException(HttpStatus.GATEWAY_TIMEOUT),
                fault("soap-env:Server.Timeout", "HOST TIMEOUT"), "not xml", ticketed("Complete", ""),
                ticketed("Incomplete", ""), result("AirTicketRS", "NotProcessed", "<s:Error type=\"Transport\"/>")
                        .replace("http://services.sabre.com/STL/v01", "x"))) {
            assertThat(ticketing(answer).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
            assertThat(server.requests).hasSize(7);
        }
        TicketOutcome partly = ticketing(ticketed("Incomplete", summary("JANE MRS", "0771")));
        assertThat(partly.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(partly.message()).contains("0771", "NO TICKET");
        assertThat(ticketing(ticketed("Complete", summary("JANE MRS", "0771"))).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
    }
}
