package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.gds.galileo.GalileoSoap;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.StoredFare;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.Traveler;
import com.odeysys.gds.galileo.importpnr.GalileoUapi.Reply;
import com.odeysys.gds.galileo.importpnr.PricedFare.BookingInfo;
import com.odeysys.gds.galileo.importpnr.PricedFare.FareInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.odeysys.gds.galileo.GalileoSoap.children;
import static com.odeysys.gds.galileo.GalileoSoap.escape;
import static com.odeysys.gds.galileo.importpnr.GalileoPnrPricing.attribute;

/**
 * Tickets an imported PNR: port of legacy {@code GalileoWSUtil.issueTicketGalileoImportPNR}. The record is read again,
 * its stored fares are replaced by the fare the agent pays, remarks are added, and the ticket is requested.
 * <p>
 * Every call is sent once. Until the ticket request nothing can have been ticketed, so any problem before it is a
 * failure. From the ticket request on, whatever does not clearly say "no ticket" is an unknown outcome.
 */
@Slf4j
@Component
class GalileoPnrTicketing {

    static final String MSG_CHANGED = "The PNR was changed after it was priced. Please import it again.";
    static final String MSG_TICKETED = "This PNR is already ticketed.";
    static final String MSG_PRICE = "Pricing Change";
    static final String MSG_NOT_CONFIRMED = "Unable to Sell Segment";
    static final String MSG_NOT_GUARANTEED = "The airline does not guarantee the price of this PNR.";
    static final String MSG_NO_ANSWER = "Galileo did not answer, the PNR was not ticketed.";
    /** Gulf Air wants an explicit commission of zero. */
    private static final String GULF_AIR = "GF";
    /** A refusal that may come after the ticket was made. */
    private static final Pattern AMBIGUOUS = Pattern.compile("time[d]?[ -]?out|no response|host error|retrieve",
            Pattern.CASE_INSENSITIVE);

    private final GalileoUapi uapi;
    private final long pauseMs;

    /** @param pauseMs wait after each change of the record, as legacy: the host needs a moment to store it */
    GalileoPnrTicketing(GalileoUapi uapi, @Value("${odeysys.galileo.modify-pause-ms:1000}") long pauseMs) {
        this.uapi = uapi;
        this.pauseMs = pauseMs;
    }

    /** Ends the ticketing before anything was ticketed. */
    private static final class Refusal extends RuntimeException {
        Refusal(String message) {
            super(message, null, false, false);
        }
    }

    /** @param priced the record as it was priced; @param solution the fare that is being paid */
    TicketOutcome issue(SupplierAccount account, GalileoPnr priced, PricedFare.Solution solution, Remarks remarks) {
        GalileoPnr record;
        try {
            record = prepare(account, priced, solution, remarks);
        } catch (Refusal e) {
            log.warn("[GalileoPnrTicketing][issue] booking={} {} not ticketed: {}", remarks.bookingRef(), priced,
                    e.getMessage());
            return TicketOutcome.failed("ERR", e.getMessage());
        } catch (RuntimeException e) {
            log.error("[GalileoPnrTicketing][issue] booking={} {} not ticketed", remarks.bookingRef(), priced, e);
            return TicketOutcome.failed("ERR", MSG_NO_ANSWER);
        }
        log.info("[GalileoPnrTicketing][issue] booking={} {} ticketing", remarks.bookingRef(), record);
        String plating = solution.fares().getFirst().attributes().getOrDefault("PlatingCarrier", "");
        return switch (uapi.call(account, GalileoUapi.AIR, ticketRequest(account, record, plating))) {
            case Reply.NoAnswer none -> none.mayHaveRun() ? TicketOutcome.unknown("AirTicketing", none.reason())
                    : TicketOutcome.failed("AirTicketing", MSG_NO_ANSWER);
            case Reply.Fault fault -> AMBIGUOUS.matcher(fault.text()).find()
                    ? TicketOutcome.unknown("AirTicketing", fault.text())
                    : TicketOutcome.failed("AirTicketing", fault.text());
            case Reply.Answer answer -> {
                try {
                    yield tickets(answer.document(), record, plating);
                } catch (RuntimeException e) {
                    log.error("[GalileoPnrTicketing][issue] booking={} unreadable ticket answer", remarks.bookingRef(),
                            e);
                    yield TicketOutcome.unknown("AirTicketing", "unreadable ticket answer");
                }
            }
        };
    }

    // ---------------------------------------------------------------- before the ticket

    private GalileoPnr prepare(SupplierAccount account, GalileoPnr priced, PricedFare.Solution solution,
                               Remarks remarks) {
        Document read = answer(uapi.call(account, GalileoUapi.UNIVERSAL_RECORD,
                GalileoImportPnrConnector.importRequest(account, priced.providerLocator())));
        GalileoPnr record = GalileoPnrReader.read(read).orElseThrow(() -> new Refusal(MSG_CHANGED));
        if (GalileoPnrReader.ticketed(read, record)) {
            throw new Refusal(MSG_TICKETED);
        }
        if (!record.sameFlights(priced) || !travelers(record).equals(travelers(priced))) {
            throw new Refusal(MSG_CHANGED);
        }
        confirmed(record);
        if (!record.fares().isEmpty()) {
            record = modify(account, record, deleteFares(record), record);
        }
        GalileoPnr withFare = modify(account, record, addFares(record, solution), null);
        confirmed(withFare);
        checkStoredFares(withFare, solution);
        GalileoPnr withRemarks = modify(account, withFare, addRemarks(remarks), withFare);
        return withRemarks.fares().size() == withFare.fares().size() ? withRemarks
                : new GalileoPnr(withFare.recordLocator(), withFare.reservationLocator(), withFare.providerLocator(),
                withRemarks.version(), withFare.travelers(), withFare.segments(), withFare.fares());
    }

    private static List<String> travelers(GalileoPnr pnr) {
        return pnr.travelers().stream().map(t -> t.type() + '/' + t.lastName() + '/' + t.firstName()).toList();
    }

    private static void confirmed(GalileoPnr record) {
        if (record.segments().stream().anyMatch(s -> !"HK".equalsIgnoreCase(s.status()))) {
            throw new Refusal(MSG_NOT_CONFIRMED);
        }
    }

    private static Document answer(Reply reply) {
        return switch (reply) {
            case Reply.Answer answer -> answer.document();
            case Reply.Fault fault -> throw new Refusal(fault.text());
            case Reply.NoAnswer none -> throw new Refusal(MSG_NO_ANSWER + " (" + none.reason() + ")");
        };
    }

    /** @param otherwise the record to go on with when the answer does not repeat it; null when it must */
    private GalileoPnr modify(SupplierAccount account, GalileoPnr record, String commands, GalileoPnr otherwise) {
        String request = "<univ:UniversalRecordModifyReq " + GalileoUapi.caller(account)
                + " ReturnRecord=\"true\" Version=\"" + record.version() + "\">"
                + "<com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/><com:ContinuityCheckOverride Key=\"C1\">"
                + record.journeys().size() + "</com:ContinuityCheckOverride><univ:RecordIdentifier "
                + "UniversalLocatorCode=\"" + escape(record.recordLocator()) + "\" ProviderCode=\"1G\" "
                + "ProviderLocatorCode=\"" + escape(record.providerLocator()) + "\"/>" + commands
                + "</univ:UniversalRecordModifyReq>";
        Document document = answer(uapi.call(account, GalileoUapi.UNIVERSAL_RECORD, request));
        if (GalileoSoap.all(document, "AirSolutionChangedInfo").stream()
                .anyMatch(info -> "Price".equalsIgnoreCase(info.getAttribute("ReasonCode")))) {
            throw new Refusal(MSG_PRICE);
        }
        pause();
        GalileoPnr changed = GalileoPnrReader.read(document).orElse(null);
        if (changed == null && otherwise == null) {
            throw new Refusal(MSG_CHANGED);
        }
        if (changed != null && changed.segments().size() == record.segments().size()) {
            return changed;
        }
        if (otherwise == null) {
            throw new Refusal(MSG_CHANGED);
        }
        int version = GalileoSoap.first(document, "UniversalRecord").map(r -> r.getAttribute("Version"))
                .map(GalileoPnrReader::number).filter(v -> v > 0).orElseThrow(() -> new Refusal(MSG_CHANGED));
        return new GalileoPnr(otherwise.recordLocator(), otherwise.reservationLocator(), otherwise.providerLocator(),
                version, otherwise.travelers(), otherwise.segments(), otherwise.fares());
    }

    private void pause() {
        try {
            Thread.sleep(pauseMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refusal(MSG_NO_ANSWER);
        }
    }

    /** One command per stored fare; fares of one group go together. */
    private static String deleteFares(GalileoPnr record) {
        StringBuilder xml = new StringBuilder();
        Set<Integer> groups = new HashSet<>();
        int command = 1;
        for (StoredFare fare : record.fares()) {
            if (fare.group() != 0 && !groups.add(fare.group())) {
                continue;
            }
            xml.append("<univ:UniversalModifyCmd Key=\"D").append(command++).append("\"><univ:AirDelete");
            attribute(xml, "ReservationLocatorCode", record.reservationLocator());
            attribute(xml, "Element", "AirPricingInfo");
            attribute(xml, "Key", fare.key());
            attribute(xml, "BookingTravelerRef", fare.travelerRef());
            xml.append("/></univ:UniversalModifyCmd>");
        }
        return xml.toString();
    }

    private static String addFares(GalileoPnr record, PricedFare.Solution solution) {
        StringBuilder xml = new StringBuilder("<univ:UniversalModifyCmd Key=\"A1\"><univ:AirAdd");
        attribute(xml, "ReservationLocatorCode", record.reservationLocator());
        xml.append('>');
        int group = 1;
        for (PricedFare fare : solution.fares()) {
            xml.append("<air:AirPricingInfo AirPricingInfoGroup=\"").append(group++).append('"');
            fare.attributes().forEach((name, value) -> attribute(xml, name, value));
            xml.append('>');
            fare.fareInfos().forEach(info -> fareInfo(xml, info, fare));
            for (int i = 0; i < fare.bookings().size(); i++) {
                BookingInfo booking = fare.bookings().get(i);
                xml.append("<air:BookingInfo");
                attribute(xml, "BookingCode", booking.bookingCode());
                attribute(xml, "CabinClass", booking.cabinClass());
                attribute(xml, "FareInfoRef", booking.fareInfoRef());
                attribute(xml, "SegmentRef", record.segments().get(i).key());
                xml.append("/>");
            }
            for (Traveler traveler : covered(fare, record, solution)) {
                xml.append("<air:PassengerType");
                attribute(xml, "BookingTravelerRef", traveler.key());
                attribute(xml, "Code", traveler.type());
                attribute(xml, "Age", traveler.type().equals("ADT") ? null : String.valueOf(traveler.age()));
                xml.append("/>");
            }
            if (fare.accountCode() != null) {
                xml.append("<air:AirPricingModifiers AccountCodeFaresOnly=\"true\"><air:AccountCodes><com:AccountCode "
                        + "Code=\"").append(escape(fare.accountCode()))
                        .append("\"/></air:AccountCodes></air:AirPricingModifiers>");
            }
            xml.append("</air:AirPricingInfo>");
        }
        return xml.append("</univ:AirAdd></univ:UniversalModifyCmd>").toString();
    }

    private static void fareInfo(StringBuilder xml, FareInfo info, PricedFare fare) {
        xml.append("<air:FareInfo");
        info.attributes().forEach((name, value) -> attribute(xml, name, value));
        xml.append('>');
        if (fare.accountCode() != null) {
            xml.append("<com:AccountCode");
            attribute(xml, "Code", fare.accountCode());
            attribute(xml, "ProviderCode", fare.attributes().get("ProviderCode"));
            attribute(xml, "SupplierCode", fare.attributes().get("PlatingCarrier"));
            xml.append("/>");
        }
        if (info.brandTier() != null) {
            // Keeps the brand: without it Galileo may store the cheapest one.
            xml.append("<air:Brand");
            attribute(xml, "Key", info.attributes().get("Key"));
            attribute(xml, "BrandID", info.brandId());
            attribute(xml, "Carrier", fare.attributes().get("PlatingCarrier"));
            attribute(xml, "BrandTier", info.brandTier());
            xml.append("/>");
        }
        xml.append("</air:FareInfo>");
    }

    /** The travelers of a fare: all of its type, children by age when several fares price them. */
    private static List<Traveler> covered(PricedFare fare, GalileoPnr record, PricedFare.Solution solution) {
        boolean only = solution.fares().stream().filter(f -> f.type().equals(fare.type())).count() == 1;
        List<Traveler> travelers = record.travelers().stream().filter(t -> t.type().equals(fare.type())
                && (only || t.age() == fare.age())).toList();
        if (travelers.size() != fare.travelers()) {
            throw new Refusal(MSG_CHANGED);
        }
        return travelers;
    }

    /** Galileo stored exactly the fare that is being paid. */
    private static void checkStoredFares(GalileoPnr record, PricedFare.Solution solution) {
        if (record.fares().stream().anyMatch(f -> !f.pricingMethod().startsWith("Guaranteed"))) {
            throw new Refusal(MSG_NOT_GUARANTEED);
        }
        BigDecimal stored = record.fares().stream().map(f -> amount(f.totalPrice())
                .multiply(BigDecimal.valueOf(f.travelers()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (record.fares().size() != solution.fares().size() || stored.compareTo(amount(solution.totalPrice())) != 0) {
            throw new Refusal(MSG_PRICE);
        }
    }

    private static BigDecimal amount(String price) {
        return new BigDecimal(price.replaceAll("[^\\d.]", ""));
    }

    private static String addRemarks(Remarks remarks) {
        StringBuilder xml = new StringBuilder("<univ:UniversalModifyCmd Key=\"R1\"><univ:UniversalAdd>");
        int key = 1;
        if (remarks.agencyName() != null && remarks.agencyCode() != null) {
            remark(xml, key++, "Agency Name -" + remarks.agencyName().replace("&", "and") + " (" + remarks.agencyCode()
                    + ")");
        }
        if (remarks.agencyPhone() != null) {
            remark(xml, key++, "Contact No. - " + remarks.agencyPhone());
        }
        remark(xml, key, "ONLINE BOOKING REF NO - " + remarks.bookingRef());
        return xml.append("</univ:UniversalAdd></univ:UniversalModifyCmd>").toString();
    }

    private static void remark(StringBuilder xml, int key, String text) {
        xml.append("<com:AccountingRemark Key=\"M").append(key).append("\" Category=\"FT\" TypeInGds=\"Other\">")
                .append("<com:RemarkData>").append(escape(text)).append("</com:RemarkData></com:AccountingRemark>");
    }

    // ---------------------------------------------------------------- the ticket

    private static String ticketRequest(SupplierAccount account, GalileoPnr record, String plating) {
        String fares = List.of("ADT", "CNN", "INF").stream().flatMap(type -> record.fares().stream()
                        .filter(f -> f.type().equals(type))).map(f -> "<air:AirPricingInfoRef Key=\"" + escape(f.key())
                        + "\"/>").collect(Collectors.joining());
        boolean gulfAir = GULF_AIR.equalsIgnoreCase(plating) || record.segments().stream()
                .anyMatch(s -> GULF_AIR.equalsIgnoreCase(s.carrier()));
        return "<air:AirTicketingReq " + GalileoUapi.caller(account) + " BulkTicket=\"false\" ReturnInfoOnFail=\"true\">"
                + "<com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/><air:AirReservationLocatorCode>"
                + escape(record.reservationLocator()) + "</air:AirReservationLocatorCode>" + fares
                + "<air:AirTicketingModifiers>" + fares
                + (gulfAir ? "<com:Commission Key=\"C1\" Level=\"Fare\" Type=\"PercentBase\" Percentage=\"0\"/>" : "")
                + "<com:FormOfPayment Key=\"F1\" Type=\"Cash\"/></air:AirTicketingModifiers></air:AirTicketingReq>";
    }

    static TicketOutcome tickets(Document document, GalileoPnr record, String plating) {
        List<TicketOutcome.Ticket> tickets = new ArrayList<>();
        Set<String> numbers = new LinkedHashSet<>();
        Set<Integer> served = new HashSet<>();
        for (Element etr : GalileoSoap.all(document, "ETR")) {
            List<String> issued = children(etr, "Ticket").stream().map(t -> t.getAttribute("TicketNumber"))
                    .filter(n -> !n.isBlank()).toList();
            if (issued.isEmpty()) {
                continue;
            }
            numbers.addAll(issued);
            int passenger = passenger(etr, record, served);
            if (passenger > 0) {
                served.add(passenger);
                tickets.add(new TicketOutcome.Ticket(passenger, issued.getFirst(), plating));
            }
        }
        List<Element> failures = GalileoSoap.all(document, "TicketFailureInfo");
        if (tickets.size() == record.travelers().size() && failures.isEmpty()) {
            return TicketOutcome.booked(null, null, null, tickets);
        }
        String messages = java.util.stream.Stream.concat(failures.stream().map(f -> f.getAttribute("Message")),
                        GalileoSoap.all(document, "ResponseMessage").stream().map(Element::getTextContent))
                .map(String::trim).filter(m -> !m.isEmpty()).distinct().collect(Collectors.joining(". "));
        if (!numbers.isEmpty()) {
            return TicketOutcome.unknown("AirTicketing", "Tickets " + String.join(", ", numbers)
                    + " were issued, but not for every passenger. " + messages);
        }
        // "Host error during ticket retrieve." and a bare "Ticket issued" both mean that tickets may exist.
        return failures.isEmpty() || AMBIGUOUS.matcher(messages).find()
                ? TicketOutcome.unknown("AirTicketing", messages.isEmpty() ? "no ticket in the answer" : messages)
                : TicketOutcome.failed("AirTicketing", messages);
    }

    /** The position (from 1) of the ticket's traveler, by key or by name; 0 when it cannot be told. */
    private static int passenger(Element etr, GalileoPnr record, Set<Integer> served) {
        Element traveler = children(etr, "BookingTraveler").stream().findFirst().orElse(null);
        if (traveler == null) {
            return 0;
        }
        List<Traveler> travelers = record.travelers();
        for (int i = 0; i < travelers.size(); i++) {
            if (travelers.get(i).key().equals(traveler.getAttribute("Key")) && !served.contains(i + 1)) {
                return i + 1;
            }
        }
        String name = GalileoPnrReader.fullName(traveler);
        for (int i = 0; i < travelers.size(); i++) {
            Traveler t = travelers.get(i);
            if (!served.contains(i + 1) && (t.lastName() + '/' + t.firstName()).toUpperCase(Locale.ROOT).equals(name)) {
                return i + 1;
            }
        }
        return 0;
    }
}
