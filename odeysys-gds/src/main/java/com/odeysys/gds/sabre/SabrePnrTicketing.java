package com.odeysys.gds.sabre;

import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.sabre.SabrePnr.Traveler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.escape;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.sabre.SabrePnrReader.path;
import static com.odeysys.gds.sabre.SabrePnrReader.text;
import static com.odeysys.gds.sabre.SabreRequests.END_TRANSACTION;
import static com.odeysys.gds.sabre.SabreRequests.GET_RESERVATION;

/**
 * Tickets an imported PNR: port of legacy {@code SabreWSUtil.issueTicketForSegmentAfterImportPnr}. In one session the
 * PNR is read again, its stored price quotes are replaced by the fare that is paid (stored only when Sabre prices it at
 * the same amount), remarks are added, the transaction is ended and the ticket is requested.
 * <p>
 * Every call is sent once. Until the ticket request nothing can have been ticketed, so any problem before it is a
 * failure. From the ticket request on, whatever does not clearly say "no ticket" is an unknown outcome.
 */
@Slf4j
@Component
class SabrePnrTicketing {

    static final String MSG_CHANGED = "The PNR was changed after it was priced. Please import it again.";
    static final String MSG_TICKETED = "This PNR is already ticketed.";
    static final String MSG_NOT_CONFIRMED = "Unable to Sell Segment";
    static final String MSG_PRICE = "Pricing has been changed, Please Re-Price Again.";
    static final String MSG_NO_QUOTE = "Sabre did not store the fare of every passenger, please price again.";
    static final String MSG_NO_ANSWER = "Sabre did not answer, the PNR was not ticketed.";

    static final String DELETE_QUOTE = "DeletePriceQuote_Action";
    static final String ARUNK = "ARUNK_Action";
    static final String REMARK = "Add_Remark_Action";
    static final String BOOK = "EnhancedAirBook_Action";
    static final String TICKET = "AirTicket_Action";
    static final String PRINTER = "LNIATA";
    static final String TICKET_COUNTRY = "ticket_country_iata_code";

    private final SabreClient client;
    private final long pauseMs;

    /** @param pauseMs wait after each change of the PNR, as legacy: the host needs a moment to store it */
    SabrePnrTicketing(SabreClient client, @Value("${odeysys.sabre.modify-pause-ms:1000}") long pauseMs) {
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
    TicketOutcome issue(SupplierAccount account, SabrePnr priced, SabreFare fare, Remarks remarks) {
        try (SabreClient.Session session = client.open(account, GET_RESERVATION, DELETE_QUOTE, ARUNK, REMARK, BOOK,
                END_TRANSACTION, TICKET, PRINTER, TICKET_COUNTRY)) {
            Map<String, String> quotes;
            try {
                quotes = prepare(session, priced, fare, remarks);
            } catch (Refusal e) {
                log.warn("[SabrePnrTicketing][issue] booking={} {} not ticketed: {}", remarks.bookingRef(), priced,
                        e.getMessage());
                return TicketOutcome.failed("ERR", e.getMessage());
            } catch (RuntimeException e) {
                log.error("[SabrePnrTicketing][issue] booking={} {} not ticketed", remarks.bookingRef(), priced, e);
                return TicketOutcome.failed("ERR", MSG_NO_ANSWER);
            }
            log.info("[SabrePnrTicketing][issue] booking={} {} ticketing", remarks.bookingRef(), priced);
            SoapReply reply = session.call(TICKET, ticketRequest(account, priced, quotes));
            try {
                return tickets(reply, priced, fare.platingCarrier());
            } catch (RuntimeException e) {
                log.error("[SabrePnrTicketing][issue] booking={} unreadable ticket answer", remarks.bookingRef(), e);
                return TicketOutcome.unknown("AirTicket", "unreadable ticket answer");
            }
        } catch (SabreClient.SessionException e) {
            return TicketOutcome.failed("ERR", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- before the ticket

    /** @return the stored price quote number of each passenger type */
    private Map<String, String> prepare(SabreClient.Session session, SabrePnr priced, SabreFare fare,
                                        Remarks remarks) {
        Document read = answer(session.call(GET_RESERVATION, SabreRequests.getReservation(priced.locator())));
        SabrePnr record = SabrePnrReader.read(read).orElseThrow(() -> new Refusal(MSG_CHANGED));
        if (SabrePnrReader.ticketed(read, record)) {
            throw new Refusal(MSG_TICKETED);
        }
        if (!record.sameAs(priced)) {
            throw new Refusal(MSG_CHANGED);
        }
        confirmed(record);
        if (!record.quotes().isEmpty()) {
            complete(session.call(DELETE_QUOTE, deleteQuotes(record)));
            pause();
        }
        // Sabre wants the surface parts of the itinerary marked before pricing; legacy ignored the answer.
        session.call(ARUNK, "<ns:ARUNK_RQ Version=\"2.0.2\"/>");
        SabreStatus remarked = SabreStatus.of(session.call(REMARK, remarks(remarks)));
        if (!remarked.complete()) {
            log.warn("[SabrePnrTicketing][prepare] {} remarks not added: {}", priced, remarked.message());
        }
        Map<String, String> quotes = stored(answer(session.call(BOOK, book(record, fare))), record, fare);
        complete(session.call(END_TRANSACTION, SabreRequests.endTransaction()));
        pause();
        return quotes;
    }

    private static void confirmed(SabrePnr record) {
        if (record.segments().stream().anyMatch(s -> !"HK".equalsIgnoreCase(s.status()))) {
            throw new Refusal(MSG_NOT_CONFIRMED);
        }
    }

    private static Document answer(SoapReply reply) {
        return switch (reply) {
            case SoapReply.Answer answer -> answer.document();
            case SoapReply.Fault fault -> throw new Refusal(fault.text());
            case SoapReply.NoAnswer none -> throw new Refusal(MSG_NO_ANSWER + " (" + none.reason() + ")");
        };
    }

    private static void complete(SoapReply reply) {
        SabreStatus status = SabreStatus.of(reply);
        if (!status.complete()) {
            throw new Refusal(status.message() == null ? MSG_NO_ANSWER : status.message());
        }
    }

    private void pause() {
        try {
            Thread.sleep(pauseMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refusal(MSG_NO_ANSWER);
        }
    }

    private static String deleteQuotes(SabrePnr record) {
        StringBuilder xml = new StringBuilder("<ns:DeletePriceQuoteRQ Version=\"2.1.0\"><ns:AirItineraryPricingInfo>");
        record.quotes().forEach(q -> xml.append("<ns:Record Number=\"").append(escape(q)).append("\"/>"));
        return xml.append("</ns:AirItineraryPricingInfo></ns:DeletePriceQuoteRQ>").toString();
    }

    private static String remarks(Remarks remarks) {
        StringBuilder xml = new StringBuilder("<ns:AddRemarkRQ Version=\"2.1.1\"><ns:RemarkInfo>");
        if (remarks.agencyName() != null && remarks.agencyCode() != null) {
            remark(xml, remarks.agencyName().replace("&", "and") + " CUST-" + remarks.agencyCode());
        }
        if (remarks.agencyPhone() != null) {
            remark(xml, "Agency Contact No  " + remarks.agencyPhone().replace("+", "").replace("-", ""));
        }
        remark(xml, "BOOKING REF NO  " + remarks.bookingRef());
        return xml.append("</ns:RemarkInfo></ns:AddRemarkRQ>").toString();
    }

    private static void remark(StringBuilder xml, String text) {
        xml.append("<ns:Remark Type=\"Invoice\"><ns:Text>").append(escape(text)).append("</ns:Text></ns:Remark>");
    }

    /** Prices and stores the fare, only at the amount that is paid. */
    private static String book(SabrePnr record, SabreFare fare) {
        return "<EnhancedAirBookRQ xmlns=\"http://services.sabre.com/sp/eab/v3_10\" version=\"3.10.0\" "
                + "HaltOnError=\"true\"><OTA_AirPriceRQ><PriceComparison AmountSpecified=\""
                + fare.total().toPlainString() + "\"/><PriceRequestInformation Retain=\"true\"><OptionalQualifiers>"
                + "<MiscQualifiers><Commission Percent=\"0.0\"/></MiscQualifiers><PricingQualifiers>"
                + (fare.corporateCode() == null ? "" : "<Account><Code>" + escape(fare.corporateCode())
                + "</Code></Account>") + SabrePnrPricing.travelers(record, "")
                + "</PricingQualifiers></OptionalQualifiers></PriceRequestInformation></OTA_AirPriceRQ>"
                + "<PostProcessing IgnoreAfter=\"false\"><RedisplayReservation WaitInterval=\"1000\"/></PostProcessing>"
                + "<PreProcessing IgnoreBefore=\"false\"><UniqueID ID=\"" + escape(record.locator())
                + "\"/></PreProcessing></EnhancedAirBookRQ>";
    }

    /** The answer of the booking: flights confirmed, the same amount, one active quote per passenger type. */
    private static Map<String, String> stored(Document document, SabrePnr record, SabreFare fare) {
        SabreStatus status = SabreStatus.of(document);
        if (!status.complete()) {
            throw new Refusal(status.message() == null ? MSG_NO_ANSWER : status.message());
        }
        if (all(document, "FlightSegment").stream().map(s -> s.getAttribute("Status")).filter(s -> !s.isBlank())
                .anyMatch(s -> !s.equals("HK") && !s.equals("SS"))) {
            throw new Refusal(MSG_NOT_CONFIRMED);
        }
        Element comparison = first(document, "PriceComparison").orElseThrow(() -> new Refusal(MSG_PRICE));
        String returned = comparison.getAttribute("AmountReturned");
        if (returned.isBlank() || new BigDecimal(returned).compareTo(fare.total()) != 0) {
            throw new Refusal(MSG_PRICE);
        }
        Map<String, String> quotes = new LinkedHashMap<>();
        for (Element quote : all(document, "ItineraryPricing").stream()
                .flatMap(p -> children(p, "PriceQuote").stream()).toList()) {
            Element itinerary = children(quote, "PricedItinerary").stream().findFirst().orElse(null);
            if (itinerary == null || "H".equals(itinerary.getAttribute("StatusCode"))) {
                continue;
            }
            if (!"A".equals(itinerary.getAttribute("StatusCode"))) {
                throw new Refusal(MSG_NO_QUOTE);
            }
            path(itinerary, "AirItineraryPricingInfo", "PassengerTypeQuantity").stream()
                    .map(t -> t.getAttribute("Code").toUpperCase(java.util.Locale.ROOT))
                    .map(code -> code.startsWith("C") ? "CNN" : code)
                    .forEach(code -> quotes.put(code, itinerary.getAttribute("RPH")));
        }
        Set<String> types = new LinkedHashSet<>();
        record.travelers().forEach(t -> types.add(t.type()));
        if (!quotes.keySet().containsAll(types) || quotes.values().stream().anyMatch(String::isBlank)) {
            throw new Refusal(MSG_NO_QUOTE);
        }
        quotes.keySet().retainAll(types);
        return quotes;
    }

    // ---------------------------------------------------------------- the ticket

    private static String ticketRequest(SupplierAccount account, SabrePnr record, Map<String, String> quotes) {
        StringBuilder records = new StringBuilder();
        new LinkedHashSet<>(quotes.values()).forEach(q -> records.append("<Record Number=\"").append(escape(q))
                .append("\"/>"));
        return "<AirTicketRQ xmlns=\"http://services.sabre.com/sp/air/ticket/v1_2_1\" version=\"1.2.1\">"
                + "<DesignatePrinter><Printers><Hardcopy LNIATA=\"" + escape(SabreClient.field(account, PRINTER))
                + "\"/><Ticket CountryCode=\"" + escape(SabreClient.field(account, TICKET_COUNTRY))
                + "\"/></Printers></DesignatePrinter><Itinerary ID=\"" + escape(record.locator()) + "\"/>"
                + "<Ticketing><FOP_Qualifiers><BasicFOP Type=\"CA\"/></FOP_Qualifiers><PricingQualifiers><PriceQuote>"
                + records + "</PriceQuote></PricingQualifiers></Ticketing><PostProcessing><EndTransaction>"
                + "<Source ReceivedFrom=\"ODEYSYS\"/></EndTransaction>"
                + "<GhostTicketCheck waitInterval=\"1000\" numAttempts=\"2\"/></PostProcessing></AirTicketRQ>";
    }

    static TicketOutcome tickets(SoapReply reply, SabrePnr record, String plating) {
        SabreStatus status = SabreStatus.of(reply);
        if (!(reply instanceof SoapReply.Answer answer)) {
            return status.certain() ? TicketOutcome.failed("AirTicket", status.message())
                    : TicketOutcome.unknown("AirTicket", status.message());
        }
        List<TicketOutcome.Ticket> tickets = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        Set<Integer> served = new HashSet<>();
        for (Element summary : all(answer.document(), "Summary")) {
            if (!"true".equalsIgnoreCase(summary.getAttribute("committed"))
                    || !"TKT".equalsIgnoreCase(text(summary, "DocumentType"))
                    || text(summary, "DocumentNumber").isEmpty()) {
                continue;
            }
            numbers.add(text(summary, "DocumentNumber"));
            int passenger = passenger(summary, record, served);
            if (passenger > 0) {
                served.add(passenger);
                tickets.add(new TicketOutcome.Ticket(passenger, text(summary, "DocumentNumber"), plating));
            }
        }
        if (status.complete() && tickets.size() == record.travelers().size()) {
            return TicketOutcome.booked(null, null, null, tickets);
        }
        if (!numbers.isEmpty()) {
            return TicketOutcome.unknown("AirTicket", "Tickets " + String.join(", ", numbers)
                    + " were issued, but not for every passenger. " + (status.message() == null ? ""
                    : status.message()));
        }
        // A complete answer without tickets, or an incomplete one, may still have made them.
        return status.certain() && !status.complete() ? TicketOutcome.failed("AirTicket", status.message())
                : TicketOutcome.unknown("AirTicket", status.message() == null ? "no ticket in the answer"
                : status.message());
    }

    /** The position (from 1) of the ticket's traveler, by name; 0 when it cannot be told. */
    private static int passenger(Element summary, SabrePnr record, Set<Integer> served) {
        SabrePnrReader.Name name = SabrePnrReader.name(text(summary, "FirstName"), text(summary, "LastName"));
        List<Traveler> travelers = record.travelers();
        for (int i = 0; i < travelers.size(); i++) {
            Traveler t = travelers.get(i);
            if (!served.contains(i + 1) && t.firstName().equals(name.first()) && t.lastName().equals(name.last())) {
                return i + 1;
            }
        }
        return 0;
    }
}
