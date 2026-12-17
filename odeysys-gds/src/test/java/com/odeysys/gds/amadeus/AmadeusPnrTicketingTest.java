package com.odeysys.gds.amadeus;

import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

import static com.odeysys.gds.amadeus.AmadeusImportPnrConnectorTest.JSON;
import static com.odeysys.gds.amadeus.AmadeusImportPnrConnectorTest.PRICE;
import static com.odeysys.gds.amadeus.AmadeusImportPnrConnectorTest.RECORD;
import static com.odeysys.gds.amadeus.AmadeusImportPnrConnectorTest.REQUEST;
import static com.odeysys.gds.amadeus.AmadeusServer.ACCOUNT;
import static com.odeysys.gds.amadeus.AmadeusServer.envelope;
import static org.assertj.core.api.Assertions.assertThat;

class AmadeusPnrTicketingTest {

    private static final Remarks REMARKS = new Remarks("BK1", "AG1", "Agency & Co", "+20-100");
    private static final String DISPLAYED = envelope("<Ticket_DisplayTSTReply>" + tst("fareList", "fareReference", "9")
            + "</Ticket_DisplayTSTReply>");
    private static final String NO_TST = envelope("<Ticket_DisplayTSTReply><applicationError><errorText>"
            + "<errorFreeText>NO TST</errorFreeText></errorText></applicationError></Ticket_DisplayTSTReply>");
    private static final String DELETED = envelope("<Ticket_DeleteTSTReply/>");
    private static final String PRICED = envelope("<Fare_PricePNRWithBookingClassReply>"
            + fare("1", "12500.00", "EGP", "PA", "2", "PA", "3") + fare("2", "9500.00", "EGP", "PA", "4")
            + fare("3", "1200.00", "EGP", "PI", "2") + "</Fare_PricePNRWithBookingClassReply>");
    private static final String CREATED = envelope("<Ticket_CreateTSTFromPricingReply>"
            + tst("tstList", "tstReference", "1") + tst("tstList", "tstReference", "2")
            + tst("tstList", "tstReference", "3") + "</Ticket_CreateTSTFromPricingReply>");
    private static final String SAVED = envelope("<PNR_Reply><pnrHeader><reservationInfo><reservation><controlNumber>"
            + "ABC123</controlNumber></reservation></reservationInfo></pnrHeader></PNR_Reply>");
    private static final String ISSUED = issueReply("O", "OK", "OK ETICKET");
    private static final String TICKETED = RECORD.replace("  </dataElementsMaster>", ticket("PAX", "2", "1")
            + ticket("INF", "2", "2") + ticket("PAX", "3", "3") + ticket("PAX", "4", "4") + "</dataElementsMaster>");

    private final AmadeusServer server = new AmadeusServer();
    private final AmadeusImportPnrConnector connector = AmadeusImportPnrConnectorTest.connector(server);
    private ImportedPnr pnr;
    private String pricing;

    @AfterEach
    void everySessionIsSignedOut() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    private TicketOutcome issue(Object... answers) {
        server.reset(RECORD, RECORD, PRICE);
        pnr = ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABC123")).pnr();
        pricing = ((Pricing.Priced) connector.price(ACCOUNT, pnr, REQUEST)).state();
        server.reset(answers);
        return connector.issue(ACCOUNT, new TicketOrder(pnr, pricing, REMARKS));
    }

    private static Object[] untilTheTicket(Object... after) {
        List<Object> answers = new ArrayList<>(List.of(RECORD, DISPLAYED, DELETED, PRICED, CREATED, SAVED, SAVED,
                RECORD));
        answers.addAll(List.of(after));
        return answers.toArray();
    }

    @Test
    void ticketsEveryPassenger() {
        TicketOutcome outcome = issue(untilTheTicket(ISSUED, TICKETED));

        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.BOOKED);
        assertThat(outcome.tickets()).containsExactly(new TicketOutcome.Ticket(1, "0771234567801", "MS"),
                new TicketOutcome.Ticket(2, "0771234567803", "MS"), new TicketOutcome.Ticket(3, "0771234567804", "MS"),
                new TicketOutcome.Ticket(4, "0771234567802", "MS"));
        assertThat(server.opened).isEqualTo(2);
        assertThat(server.actions).extracting(a -> a.substring(a.lastIndexOf('/') + 1)).containsExactly(
                "PNR_Retrieve", "Ticket_Display_TST", "Ticket_Delete_TST", "Fare_PricePNRWithBookingClass",
                "CreateTSTFromPricing", "PNR_AddMultiElements", "PNR_AddMultiElements", "PNR_Retrieve",
                "DocIssuance_IssueTicket", "PNR_Retrieve");
        server.requests.forEach(r -> assertThat(SoapXml.parse(r.getBytes())).isPresent());
        assertThat(server.requests.get(2)).contains("<uniqueReference>9</uniqueReference>");
        assertThat(server.requests.get(3)).contains("<type>P</type><value>2</value></referenceDetails>"
                        + "<referenceDetails><type>P</type><value>3</value></referenceDetails><referenceDetails><type>P"
                        + "</type><value>4</value></referenceDetails><referenceDetails><type>S</type><value>1</value>",
                "<attributeType>YOWADT</attributeType></criteriaDetails></optionDetail><paxSegTstReference>"
                        + "<referenceDetails><type>S</type><value>1</value></referenceDetails><referenceDetails><type>S"
                        + "</type><value>2</value>", "<pricingOptionKey>RP</pricingOptionKey>",
                "<currencyIsoCode>EGP</currencyIsoCode>");
        assertThat(server.requests.get(4)).contains("<uniqueReference>1</uniqueReference>",
                "<uniqueReference>3</uniqueReference>");
        assertThat(server.requests.get(5)).contains("<optionCode>0</optionCode>",
                "<longFreetext>Agency &amp; Co (AG1)</longFreetext>", "<longFreetext>+20-100</longFreetext>",
                "ONLINE BOOKING REF NO - BK1", "<identification>CA</identification>");
        assertThat(server.requests.get(6)).contains("<optionCode>11</optionCode>", "<segmentName>RF</segmentName>");
        assertThat(server.requests.get(7)).contains("TransactionStatusCode=\"Start\"");
        assertThat(server.requests.get(8)).contains("<indicator>ET</indicator>", "<type>TS</type><value>1</value>",
                "<value>3</value>");
        assertThat(server.requests.get(9)).doesNotContain("awsse:Session");
    }

    @Test
    void anExistingFareNeedsNoDeletion() {
        Object[] answers = untilTheTicket(ISSUED, TICKETED);
        List<Object> list = new ArrayList<>(List.of(answers));
        list.set(1, NO_TST);
        list.remove(2);
        assertThat(issue(list.toArray()).status()).isEqualTo(TicketOutcome.Status.BOOKED);
    }

    @Test
    void aChangeBeforeTheTicketIsAFailure() {
        String changed = RECORD.replace("<firstName>JOHNMR</firstName>", "<firstName>JACKMR</firstName>");
        String waitlisted = RECORD.replaceFirst("<status>HK</status></relatedProduct>",
                "<status>HN</status></relatedProduct>");
        assertThat(issue(changed).message()).isEqualTo(AmadeusPnrTicketing.MSG_CHANGED);
        assertThat(issue(waitlisted).message()).isEqualTo(AmadeusPnrTicketing.MSG_NOT_CONFIRMED);
        assertThat(issue(TICKETED).message()).isEqualTo(AmadeusPnrTicketing.MSG_TICKETED);
        // The second session reads the PNR again before the ticket request.
        assertThat(issue(RECORD, DISPLAYED, DELETED, PRICED, CREATED, SAVED, SAVED, changed).message())
                .isEqualTo(AmadeusPnrTicketing.MSG_CHANGED);
        assertThat(server.actions).noneMatch(a -> a.endsWith("DocIssuance_IssueTicket"));
    }

    @Test
    void anotherPriceIsAFailure() {
        String dearer = PRICED.replace("<fareAmount>9500.00</fareAmount>", "<fareAmount>9600.00</fareAmount>");
        TicketOutcome outcome = issue(RECORD, DISPLAYED, DELETED, dearer);
        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(outcome.message()).isEqualTo(AmadeusPnrTicketing.MSG_PRICE);
        String refused = envelope("<Fare_PricePNRWithBookingClassReply><applicationError><errorOrWarningCodeDetails>"
                + "<errorDetails><errorCode>0</errorCode></errorDetails></errorOrWarningCodeDetails>"
                + "<errorWarningDescription><freeText>NO FARE</freeText></errorWarningDescription></applicationError>"
                + "</Fare_PricePNRWithBookingClassReply>");
        assertThat(issue(RECORD, DISPLAYED, DELETED, refused).message()).isEqualTo("NO FARE");
        assertThat(issue(RECORD, DISPLAYED, DELETED, PRICED.replace(">EGP<", ">USD<")).message())
                .isEqualTo(AmadeusPnrTicketing.MSG_PRICE);
    }

    @Test
    void aProblemBeforeTheTicketIsAFailure() {
        String error = envelope("<PNR_Reply><pnrHeader><reservationInfo><reservation><controlNumber>ABC123"
                + "</controlNumber></reservation></reservationInfo></pnrHeader><generalErrorInfo>"
                + "<errorOrWarningCodeDetails><errorDetails><errorCode>1</errorCode><errorCategory>EC</errorCategory>"
                + "</errorDetails></errorOrWarningCodeDetails><errorWarningDescription><freeText>SIMULTANEOUS CHANGES"
                + "</freeText></errorWarningDescription></generalErrorInfo></PNR_Reply>");
        assertThat(issue(RECORD, DISPLAYED, DELETED, PRICED, CREATED, SAVED, error).message())
                .isEqualTo("SIMULTANEOUS CHANGES");
        assertThat(issue(RECORD, DISPLAYED, DELETED, PRICED, envelope("<Ticket_CreateTSTFromPricingReply>"
                + tst("tstList", "tstReference", "1") + "</Ticket_CreateTSTFromPricingReply>")).message())
                .isEqualTo(AmadeusPnrTicketing.MSG_NO_FARE);
        TicketOutcome timeout = issue(RECORD, DISPLAYED, DELETED, PRICED, CREATED, SAVED,
                new ResourceAccessException("t", new SocketTimeoutException("Read timed out")));
        assertThat(timeout.status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(server.actions).noneMatch(a -> a.endsWith("DocIssuance_IssueTicket"));
    }

    @Test
    void aTicketRequestWithoutAClearAnswerIsUnknown() {
        TicketOutcome timeout = issue(untilTheTicket(new ResourceAccessException("t",
                new SocketTimeoutException("Read timed out"))));
        assertThat(timeout.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        TicketOutcome server500 = issue(untilTheTicket(AmadeusServer.fault("soap:Server", "SYSTEM ERROR")));
        assertThat(server500.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        TicketOutcome odd = issue(untilTheTicket(issueReply("", "", "")));
        assertThat(odd.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(server.actions.stream().filter(a -> a.endsWith("DocIssuance_IssueTicket"))).hasSize(1);
    }

    @Test
    void aRefusalCountsOnlyWhenThePnrShowsNoTicket() {
        String refused = issueReply("X", "7", "TST EXPIRED");
        TicketOutcome failed = issue(untilTheTicket(refused, RECORD));
        assertThat(failed.status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(failed.message()).isEqualTo("TST EXPIRED");
        assertThat(issue(untilTheTicket(refused, TICKETED)).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(issue(untilTheTicket(refused, new ResourceAccessException("t"))).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(issue(untilTheTicket(AmadeusServer.fault("soap:Client", "INVALID"), RECORD)).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void partialTicketsAreUnknown() {
        String some = RECORD.replace("  </dataElementsMaster>", ticket("PAX", "2", "1") + "</dataElementsMaster>");
        TicketOutcome partial = issue(untilTheTicket(ISSUED, some));
        assertThat(partial.status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(partial.message()).contains("0771234567801");
        assertThat(issue(untilTheTicket(ISSUED, new ResourceAccessException("t"))).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
    }

    @Test
    void negotiatedFaresAreRepricedAsSuch() {
        AmadeusFare fare = new AmadeusFare(new BigDecimal("100"), "MS", java.util.Map.of("1", "B1", "2", "B1"), true);
        AmadeusPnr record = JSON.readValue(retrievedState(), AmadeusPnr.class);
        assertThat(AmadeusPnrTicketing.priceRequest(record, fare, "EGP")).contains("<pricingOptionKey>RU")
                .doesNotContain("<pricingOptionKey>RP");
    }

    private String retrievedState() {
        server.reset(RECORD);
        return ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABC123")).pnr().state();
    }

    // ---------------------------------------------------------------- answers

    private static String tst(String list, String reference, String number) {
        return "<" + list + "><" + reference + "><referenceType>TST</referenceType><uniqueReference>" + number
                + "</uniqueReference></" + reference + "></" + list + ">";
    }

    private static String fare(String number, String total, String currency, String... references) {
        StringBuilder refs = new StringBuilder();
        for (int i = 0; i < references.length; i += 2) {
            refs.append("<refDetails><refQualifier>").append(references[i]).append("</refQualifier><refNumber>")
                    .append(references[i + 1]).append("</refNumber></refDetails>");
        }
        return "<fareList><fareReference><referenceType>TST</referenceType><uniqueReference>" + number
                + "</uniqueReference></fareReference><paxSegReference>" + refs + "</paxSegReference>"
                + "<fareDataInformation><fareDataSupInformation><fareDataQualifier>B</fareDataQualifier><fareAmount>1"
                + "</fareAmount><fareCurrency>USD</fareCurrency></fareDataSupInformation><fareDataSupInformation>"
                + "<fareDataQualifier>712</fareDataQualifier><fareAmount>" + total + "</fareAmount><fareCurrency>"
                + currency + "</fareCurrency></fareDataSupInformation></fareDataInformation></fareList>";
    }

    private static String issueReply(String status, String code, String text) {
        return envelope("<DocIssuance_IssueTicketReply><processingStatus><statusCode>" + status + "</statusCode>"
                + "</processingStatus><errorGroup><errorOrWarningCodeDetails><errorDetails><errorCode>" + code
                + "</errorCode></errorDetails></errorOrWarningCodeDetails><errorWarningDescription><freeText>" + text
                + "</freeText></errorWarningDescription></errorGroup></DocIssuance_IssueTicketReply>");
    }

    private static String ticket(String kind, String passenger, String last) {
        return "<dataElementsIndiv><elementManagementData><segmentName>FA</segmentName></elementManagementData>"
                + "<otherDataFreetext><freetextDetail><subjectQualifier>3</subjectQualifier><type>P06</type>"
                + "</freetextDetail><longFreetext>" + kind + " 077-123456780" + last + "/ETMS/EGP12500/20DEC26/"
                + "CAIEG2100/00000000</longFreetext></otherDataFreetext><referenceForDataElement><reference>"
                + "<qualifier>PT</qualifier><number>" + passenger + "</number></reference><reference><qualifier>ST"
                + "</qualifier><number>1</number></reference><reference><qualifier>ST</qualifier><number>2</number>"
                + "</reference></referenceForDataElement></dataElementsIndiv>";
    }
}
