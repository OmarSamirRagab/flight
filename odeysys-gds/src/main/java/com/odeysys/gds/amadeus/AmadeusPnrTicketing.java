package com.odeysys.gds.amadeus;

import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.amadeus.AmadeusPnr.Segment;
import com.odeysys.gds.amadeus.AmadeusPnr.Traveler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.escape;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.RETRIEVE;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.text;

/**
 * Tickets an imported PNR: port of legacy {@code AmadeusWSUtil.issueTicketForSegmentAfterImportPnr} and
 * {@code issueTicketAfterImportPNR}. In a first session the PNR is read again, its stored fares (TSTs) are replaced by
 * the fare that is paid (stored only when Amadeus prices it at the same amount), remarks and a cash form of payment are
 * added and the transaction is ended. After a pause, as legacy, a second session reads the PNR again and requests the
 * tickets of the stored fares; the tickets are then read from the PNR.
 * <p>
 * Every call is sent once. Until the ticket request nothing can have been ticketed, so any problem before it is a
 * failure. From the ticket request on, whatever does not clearly say "no ticket" is an unknown outcome.
 */
@Slf4j
@Component
class AmadeusPnrTicketing {

    static final String MSG_CHANGED = "The PNR was changed after it was priced. Please import it again.";
    static final String MSG_TICKETED = "This PNR is already ticketed.";
    static final String MSG_NOT_CONFIRMED = "Unable to Sell Segment";
    static final String MSG_PRICE = "Pricing has been changed, Please Re-Price Again.";
    static final String MSG_NO_FARE = "Amadeus did not store the fare of every passenger, please price again.";
    static final String MSG_NO_ANSWER = "Amadeus did not answer, the PNR was not ticketed.";

    static final String DISPLAY_TST = "Ticket_Display_TST_action";
    static final String DELETE_TST = "Ticket_Delete_TST_action";
    static final String PRICE = "Fare_PricePNRWithBookingClass_action";
    static final String CREATE_TST = "CreateTSTFromPricing_action";
    static final String ADD_ELEMENTS = "PNR_AddMultiElements_action";
    static final String ISSUE = "DocIssuance_IssueTicket_action";
    private static final String RECEIVED_FROM = "ODEYSYS";

    private final AmadeusClient client;
    private final long pauseMs;

    /** @param pauseMs wait between storing the fare and the ticket request, as legacy: the airline updates its PNR */
    AmadeusPnrTicketing(AmadeusClient client, @Value("${odeysys.amadeus.ticket-pause-ms:20000}") long pauseMs) {
        this.client = client;
        this.pauseMs = pauseMs;
    }

    /** Ends the ticketing before anything was ticketed. */
    private static final class Refusal extends RuntimeException {
        Refusal(String message) {
            super(message, null, false, false);
        }
    }

    /** @param priced the PNR as it was priced; @param fare the price that is being paid */
    TicketOutcome issue(SupplierAccount account, AmadeusPnr priced, AmadeusFare fare, Remarks remarks) {
        List<String> fares;
        SoapReply reply = null;
        boolean requested = false;
        try {
            try (AmadeusClient.Session session = client.open(account, RETRIEVE, DISPLAY_TST, DELETE_TST, PRICE,
                    CREATE_TST, ADD_ELEMENTS)) {
                fares = store(session, account, priced, fare, remarks);
            }
            pause();
            try (AmadeusClient.Session session = client.open(account, RETRIEVE, ISSUE)) {
                read(session, priced);
                log.info("[AmadeusPnrTicketing][issue] booking={} {} ticketing", remarks.bookingRef(), priced);
                requested = true;
                reply = session.call(ISSUE, issueRequest(fares));
            }
        } catch (AmadeusClient.SessionException | Refusal e) {
            log.warn("[AmadeusPnrTicketing][issue] booking={} {} not ticketed: {}", remarks.bookingRef(), priced,
                    e.getMessage());
            return TicketOutcome.failed("ERR", e.getMessage());
        } catch (RuntimeException e) {
            if (requested && reply == null) {
                log.error("[AmadeusPnrTicketing][issue] booking={} {} ticket request failed", remarks.bookingRef(),
                        priced, e);
                return TicketOutcome.unknown("DocIssuance", "the ticket request failed: "
                        + e.getClass().getSimpleName());
            }
            log.error("[AmadeusPnrTicketing][issue] booking={} {} not ticketed", remarks.bookingRef(), priced, e);
            return TicketOutcome.failed("ERR", MSG_NO_ANSWER);
        }
        try {
            return outcome(account, reply, priced, fare.platingCarrier());
        } catch (RuntimeException e) {
            log.error("[AmadeusPnrTicketing][issue] booking={} unreadable ticket answer", remarks.bookingRef(), e);
            return TicketOutcome.unknown("DocIssuance", "unreadable ticket answer");
        }
    }

    // ---------------------------------------------------------------- before the ticket

    /** @return the references of the stored fares (TSTs) */
    private static List<String> store(AmadeusClient.Session session, SupplierAccount account, AmadeusPnr priced,
                                      AmadeusFare fare, Remarks remarks) {
        AmadeusPnr record = read(session, priced);
        List<String> stored = fareReferences(answer(session.call(DISPLAY_TST, "<Ticket_DisplayTST><displayMode>"
                + "<attributeDetails><attributeType>ALL</attributeType></attributeDetails></displayMode>"
                + "</Ticket_DisplayTST>")), "fareList", "fareReference");
        if (!stored.isEmpty()) {
            noError(answer(session.call(DELETE_TST, deleteRequest(stored))));
        }
        Document pricedNow = answer(session.call(PRICE, priceRequest(record, fare, account.currency())));
        noError(pricedNow);
        List<String> temporary = samePrice(pricedNow, fare, account.currency());
        Document created = answer(session.call(CREATE_TST, createRequest(temporary)));
        noError(created);
        List<String> fares = fareReferences(created, "tstList", "tstReference");
        if (fares.size() != temporary.size()) {
            throw new Refusal(MSG_NO_FARE);
        }
        pnrDone(answer(session.call(ADD_ELEMENTS, elements(remarks))), record);
        pnrDone(answer(session.call(ADD_ELEMENTS, "<PNR_AddMultiElements><pnrActions><optionCode>11</optionCode>"
                + "<optionCode>30</optionCode></pnrActions><dataElementsMaster><marker1/>" + receivedFrom()
                + "</dataElementsMaster></PNR_AddMultiElements>")), record);
        return fares;
    }

    /** Reads the PNR in the session: it must be the one that was priced, confirmed and not ticketed. */
    private static AmadeusPnr read(AmadeusClient.Session session, AmadeusPnr priced) {
        Element reply = AmadeusPnrReply.reply(answer(session.call(RETRIEVE, AmadeusPnrReply.retrieve(
                priced.locator())))).filter(r -> AmadeusPnrReply.isPnr(r, priced.locator()))
                .orElseThrow(() -> new Refusal(MSG_CHANGED));
        AmadeusPnr record = AmadeusPnrReader.read(reply).orElseThrow(() -> new Refusal(MSG_CHANGED));
        if (AmadeusPnrReader.ticketed(reply, record.segments())) {
            throw new Refusal(MSG_TICKETED);
        }
        if (record.segments().stream().anyMatch(s -> !"HK".equalsIgnoreCase(s.status()))) {
            throw new Refusal(MSG_NOT_CONFIRMED);
        }
        if (!record.sameAs(priced)) {
            throw new Refusal(MSG_CHANGED);
        }
        return record;
    }

    private static Document answer(SoapReply reply) {
        return switch (reply) {
            case SoapReply.Answer answer -> answer.document();
            case SoapReply.Fault fault -> throw new Refusal(fault.text());
            case SoapReply.NoAnswer none -> throw new Refusal(MSG_NO_ANSWER + " (" + none.reason() + ")");
        };
    }

    /** Ticket and fare services answer an error in {@code applicationError} or {@code errorGroup}. */
    private static void noError(Document document) {
        Optional<Element> error = first(document, "applicationError").or(() -> first(document, "errorGroup"));
        if (error.isPresent()) {
            throw new Refusal(first(error.get(), "errorWarningDescription").flatMap(d -> text(d, "freeText"))
                    .or(() -> text(error.get(), "errorCode").map(c -> "Amadeus error " + c)).orElse(MSG_NO_ANSWER));
        }
    }

    private static void pnrDone(Document document, AmadeusPnr record) {
        Element reply = AmadeusPnrReply.reply(document).orElseThrow(() -> new Refusal(MSG_NO_ANSWER));
        AmadeusPnrReply.error(reply).ifPresent(error -> {
            throw new Refusal(error);
        });
        if (!AmadeusPnrReply.isPnr(reply, record.locator())) {
            throw new Refusal(MSG_NO_ANSWER);
        }
    }

    private static List<String> fareReferences(Document document, String list, String reference) {
        return all(document, list).stream().flatMap(l -> first(l, reference).stream())
                .filter(r -> text(r, "referenceType").filter("TST"::equalsIgnoreCase).isPresent())
                .flatMap(r -> text(r, "uniqueReference").stream()).toList();
    }

    private static String deleteRequest(List<String> fares) {
        StringBuilder xml = new StringBuilder("<Ticket_DeleteTST><deleteMode><attributeDetails><attributeType>SEL"
                + "</attributeType></attributeDetails></deleteMode>");
        fares.forEach(f -> xml.append("<psaList><itemReference><referenceType>TST</referenceType><uniqueReference>")
                .append(escape(f)).append("</uniqueReference></itemReference></psaList>"));
        return xml.append("</Ticket_DeleteTST>").toString();
    }

    /**
     * Legacy {@code getFareRePricingPNRWithBookingClassInSeries}: the passengers (an infant goes with its adult) and
     * flights of the PNR, each fare basis of the pricing for its flights, the fare types and the currency.
     */
    static String priceRequest(AmadeusPnr record, AmadeusFare fare, String currency) {
        StringBuilder xml = new StringBuilder("<Fare_PricePNRWithBookingClass><pricingOptionGroup><pricingOptionKey>"
                + "<pricingOptionKey>SEL</pricingOptionKey></pricingOptionKey><paxSegTstReference>");
        record.travelers().stream().filter(t -> !t.type().equals("INF")).map(Traveler::tattoo).distinct()
                .forEach(t -> reference(xml, "P", t));
        record.segments().forEach(s -> reference(xml, "S", s.tattoo()));
        xml.append("</paxSegTstReference></pricingOptionGroup>");
        Map<String, List<String>> bases = new LinkedHashMap<>();
        for (Segment segment : record.segments()) {
            String basis = fare.fareBases().get(segment.tattoo());
            if (basis != null) {
                bases.computeIfAbsent(basis, b -> new ArrayList<>()).add(segment.tattoo());
            }
        }
        bases.forEach((basis, segments) -> {
            xml.append("<pricingOptionGroup><pricingOptionKey><pricingOptionKey>FBA</pricingOptionKey>"
                    + "</pricingOptionKey><optionDetail><criteriaDetails><attributeType>").append(escape(basis))
                    .append("</attributeType></criteriaDetails></optionDetail><paxSegTstReference>");
            segments.forEach(s -> reference(xml, "S", s));
            xml.append("</paxSegTstReference></pricingOptionGroup>");
        });
        for (String type : fare.negotiated() ? List.of("RU") : List.of("RP", "RU")) {
            xml.append("<pricingOptionGroup><pricingOptionKey><pricingOptionKey>").append(type)
                    .append("</pricingOptionKey></pricingOptionKey></pricingOptionGroup>");
        }
        return xml.append("<pricingOptionGroup><pricingOptionKey><pricingOptionKey>FCO</pricingOptionKey>"
                        + "</pricingOptionKey><currency><firstCurrencyDetails><currencyQualifier>FCO"
                        + "</currencyQualifier><currencyIsoCode>").append(escape(currency))
                .append("</currencyIsoCode></firstCurrencyDetails></currency></pricingOptionGroup>"
                        + "</Fare_PricePNRWithBookingClass>").toString();
    }

    private static void reference(StringBuilder xml, String type, String value) {
        xml.append("<referenceDetails><type>").append(type).append("</type><value>").append(escape(value))
                .append("</value></referenceDetails>");
    }

    /**
     * The fares of the pricing must add up to the amount that is paid, in its currency.
     *
     * @return the references of the fares, to store them
     */
    private static List<String> samePrice(Document document, AmadeusFare fare, String currency) {
        List<Element> fares = all(document, "fareList");
        if (fares.isEmpty()) {
            throw new Refusal(MSG_NO_FARE);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Element each : fares) {
            Element amount = all(each, "fareDataSupInformation").stream()
                    .filter(a -> text(a, "fareDataQualifier").filter("712"::equals).isPresent()).findFirst()
                    .orElseThrow(() -> new Refusal(MSG_PRICE));
            if (!text(amount, "fareCurrency").orElse("").equalsIgnoreCase(currency)) {
                throw new Refusal(MSG_PRICE);
            }
            int travelers = first(each, "paxSegReference").map(r -> children(r, "refDetails").size()).orElse(0);
            total = total.add(new BigDecimal(text(amount, "fareAmount").orElseThrow(() -> new Refusal(MSG_PRICE)))
                    .multiply(BigDecimal.valueOf(travelers)));
        }
        if (total.compareTo(fare.total()) != 0) {
            throw new Refusal(MSG_PRICE);
        }
        List<String> references = fareReferences(document, "fareList", "fareReference");
        if (references.size() != fares.size()) {
            throw new Refusal(MSG_NO_FARE);
        }
        return references;
    }

    private static String createRequest(List<String> fares) {
        StringBuilder xml = new StringBuilder("<Ticket_CreateTSTFromPricing>");
        fares.forEach(f -> xml.append("<psaList><itemReference><referenceType>TST</referenceType><uniqueReference>")
                .append(escape(f)).append("</uniqueReference></itemReference></psaList>"));
        return xml.append("</Ticket_CreateTSTFromPricing>").toString();
    }

    /** Legacy {@code getPNRAddMultiElementsImportPNR}: the agency, the booking reference and a cash payment. */
    static String elements(Remarks remarks) {
        StringBuilder xml = new StringBuilder("<PNR_AddMultiElements><pnrActions><optionCode>0</optionCode>"
                + "</pnrActions><dataElementsMaster><marker1/>").append(receivedFrom());
        if (remarks.agencyName() != null && remarks.agencyCode() != null) {
            agency(xml, remarks.agencyName() + " (" + remarks.agencyCode() + ")");
        }
        if (remarks.agencyPhone() != null) {
            agency(xml, remarks.agencyPhone());
        }
        xml.append("<dataElementsIndiv><elementManagementData><segmentName>RM</segmentName></elementManagementData>"
                + "<miscellaneousRemark><remarks><type>RM</type><freetext>ONLINE BOOKING REF NO - ")
                .append(escape(remarks.bookingRef())).append("</freetext></remarks></miscellaneousRemark>"
                        + "</dataElementsIndiv>");
        xml.append("<dataElementsIndiv><elementManagementData><segmentName>FP</segmentName></elementManagementData>"
                + "<formOfPayment><fop><identification>CA</identification></fop></formOfPayment>"
                + "</dataElementsIndiv>");
        return xml.append("</dataElementsMaster></PNR_AddMultiElements>").toString();
    }

    private static void agency(StringBuilder xml, String text) {
        xml.append("<dataElementsIndiv><elementManagementData><segmentName>ABU</segmentName></elementManagementData>"
                + "<freetextData><freetextDetail><subjectQualifier>3</subjectQualifier><type>P08</type>"
                + "</freetextDetail><longFreetext>").append(escape(text)).append("</longFreetext></freetextData>"
                + "</dataElementsIndiv>");
    }

    private static String receivedFrom() {
        return "<dataElementsIndiv><elementManagementData><reference><qualifier>OT</qualifier><number>1</number>"
                + "</reference><segmentName>RF</segmentName></elementManagementData><freetextData><freetextDetail>"
                + "<subjectQualifier>3</subjectQualifier><type>P22</type></freetextDetail><longFreetext>"
                + RECEIVED_FROM + "</longFreetext></freetextData></dataElementsIndiv>";
    }

    private void pause() {
        try {
            Thread.sleep(pauseMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refusal(MSG_NO_ANSWER);
        }
    }

    // ---------------------------------------------------------------- the ticket

    static String issueRequest(List<String> fares) {
        StringBuilder xml = new StringBuilder("<DocIssuance_IssueTicket xmlns=\"http://xml.amadeus.com/TTKTIQ_15_1_1A\">"
                + "<optionGroup><switches><statusDetails><indicator>ET</indicator></statusDetails></switches>"
                + "</optionGroup><selection>");
        fares.forEach(f -> xml.append("<referenceDetails><type>TS</type><value>").append(escape(f))
                .append("</value></referenceDetails>"));
        return xml.append("</selection></DocIssuance_IssueTicket>").toString();
    }

    /**
     * Legacy took "OK ETICKET" as ticketed and read the tickets from the PNR. A refusal counts only when the PNR then
     * shows no ticket; a server fault or a call without answer may have ticketed.
     */
    private TicketOutcome outcome(SupplierAccount account, SoapReply reply, AmadeusPnr record, String plating) {
        String message;
        switch (reply) {
            case SoapReply.Answer answer -> {
                String code = first(answer.document(), "errorDetails").flatMap(d -> text(d, "errorCode")).orElse("");
                message = first(answer.document(), "errorWarningDescription").flatMap(d -> text(d, "freeText"))
                        .orElse(code.isEmpty() ? "no answer to the ticket request" : "Amadeus error " + code);
                if (code.equalsIgnoreCase("OK") && message.contains("OK ETICKET")) {
                    return tickets(account, record, plating, message);
                }
                String status = first(answer.document(), "processingStatus").flatMap(p -> text(p, "statusCode"))
                        .orElse("");
                if (!status.equalsIgnoreCase("X")) {
                    return TicketOutcome.unknown("DocIssuance", message);
                }
            }
            case SoapReply.Fault fault -> {
                if (!fault.code().contains("Client")) {
                    return TicketOutcome.unknown("DocIssuance", fault.text());
                }
                message = fault.text();
            }
            case SoapReply.NoAnswer none -> {
                return none.mayHaveRun() ? TicketOutcome.unknown("DocIssuance", "Amadeus did not answer: "
                        + none.reason()) : TicketOutcome.failed("DocIssuance", MSG_NO_ANSWER);
            }
        }
        Optional<Map<Integer, String>> issued = issued(account, record);
        return issued.isPresent() && issued.get().isEmpty() ? TicketOutcome.failed("DocIssuance", message)
                : TicketOutcome.unknown("DocIssuance", message);
    }

    private TicketOutcome tickets(SupplierAccount account, AmadeusPnr record, String plating, String message) {
        Optional<Map<Integer, String>> issued = issued(account, record);
        if (issued.isEmpty()) {
            return TicketOutcome.unknown("DocIssuance", message + ", but the tickets could not be read");
        }
        List<TicketOutcome.Ticket> tickets = issued.get().entrySet().stream()
                .map(e -> new TicketOutcome.Ticket(e.getKey(), e.getValue(), plating)).toList();
        if (tickets.size() == record.travelers().size()) {
            return TicketOutcome.booked(null, null, null, tickets);
        }
        return TicketOutcome.unknown("DocIssuance", "Tickets " + tickets.stream().map(TicketOutcome.Ticket::number)
                .collect(Collectors.joining(", ")) + " were issued, but not for every passenger.");
    }

    /**
     * The tickets in the PNR by passenger position (from 1): FA elements, "PAX" for an adult or child and "INF" for an
     * infant of the passenger reference. Empty when the PNR could not be read.
     */
    private Optional<Map<Integer, String>> issued(SupplierAccount account, AmadeusPnr record) {
        SoapReply reply;
        try {
            reply = client.stateless(account, RETRIEVE, AmadeusPnrReply.retrieve(record.locator()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        Optional<Element> pnr = reply instanceof SoapReply.Answer answer ? AmadeusPnrReply.reply(answer.document())
                .filter(r -> AmadeusPnrReply.isPnr(r, record.locator())) : Optional.empty();
        if (pnr.isEmpty()) {
            return Optional.empty();
        }
        Set<String> flights = record.segments().stream().map(Segment::tattoo).collect(Collectors.toSet());
        Map<Integer, String> tickets = new TreeMap<>();
        Set<Integer> served = new HashSet<>();
        for (Element element : AmadeusPnrReply.dataElements(pnr.get())) {
            if (!"FA".equals(AmadeusPnrReply.segmentName(element))) {
                continue;
            }
            List<Element> references = first(element, "referenceForDataElement").map(r -> children(r, "reference"))
                    .orElse(List.of());
            if (references.stream().noneMatch(r -> qualified(r, "ST") && flights.contains(text(r, "number")
                    .orElse("")))) {
                continue;
            }
            String text = first(element, "otherDataFreetext").flatMap(t -> text(t, "longFreetext")).orElse("");
            String number = text.replaceFirst("^(PAX|INF)\\s+", "").split("/")[0].replace("-", "").trim();
            if (!number.matches("\\d{13}")) {
                continue;
            }
            boolean infant = text.startsWith("INF");
            for (Element reference : references.stream().filter(r -> qualified(r, "PT")).toList()) {
                String tattoo = text(reference, "number").orElse("");
                for (int i = 0; i < record.travelers().size(); i++) {
                    Traveler traveler = record.travelers().get(i);
                    if (traveler.tattoo().equals(tattoo) && traveler.type().equals("INF") == infant
                            && served.add(i + 1)) {
                        tickets.put(i + 1, number);
                        break;
                    }
                }
            }
        }
        return Optional.of(tickets);
    }

    private static boolean qualified(Element reference, String qualifier) {
        return text(reference, "qualifier").filter(qualifier::equalsIgnoreCase).isPresent();
    }
}
