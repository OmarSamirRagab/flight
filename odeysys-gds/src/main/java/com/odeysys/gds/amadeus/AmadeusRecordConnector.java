package com.odeysys.gds.amadeus;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.CANCEL;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.RETRIEVE;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.text;

/**
 * The booking record of an Amadeus PNR: reads its time limit and cancels it, both stateless as legacy
 * {@code AmadeusWSUtil.syncPNRRetrieveResponse} and {@code releaseHoldPNRResponse}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AmadeusRecordConnector implements SupplierRecordConnector {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("ddMMuu");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmm");
    /** The airline's "advise ticketing by" message and its option elements (cancellation, warning). */
    private static final String ADVISE_TICKETING = "ADTK";
    private static final List<String> AIRLINE_OPTIONS = List.of("OPC", "OPW");

    private final AmadeusClient client;

    @Override
    public boolean supports(String supplierName) {
        return AmadeusClient.SUPPLIER.equalsIgnoreCase(supplierName);
    }

    /**
     * Legacy read the PNR but took no time from it. Here: the ticketing time limit of the TK element when it is one
     * (TKTL), and the airline's ADTK requests and OPC/OPW option elements, one per line.
     */
    @Override
    public Optional<TimeLimitResponse> timeLimit(SupplierAccount account, String supplierPnr) {
        if (supplierPnr == null || supplierPnr.isBlank()) {
            return Optional.empty();
        }
        try {
            return switch (client.stateless(account, RETRIEVE, AmadeusPnrReply.retrieve(supplierPnr))) {
                case SoapReply.Answer answer -> AmadeusPnrReply.reply(answer.document())
                        .filter(reply -> AmadeusPnrReply.isPnr(reply, supplierPnr))
                        .map(reply -> new TimeLimitResponse(ticketingLimit(reply), null, airlineLimits(reply)));
                case SoapReply.Fault fault -> {
                    log.warn("[AmadeusRecordConnector][timeLimit] pnr={} {}", supplierPnr, fault.text());
                    yield Optional.empty();
                }
                case SoapReply.NoAnswer none -> {
                    log.warn("[AmadeusRecordConnector][timeLimit] pnr={} not read: {}", supplierPnr, none.reason());
                    yield Optional.empty();
                }
            };
        } catch (AmadeusClient.SessionException e) {
            return Optional.empty();
        }
    }

    /** "2026-12-20 23:59:00" from a TKTL element, null without one. */
    static String ticketingLimit(Element reply) {
        return AmadeusPnrReply.dataElements(reply).stream().filter(e -> "TK".equals(AmadeusPnrReply.segmentName(e)))
                .flatMap(e -> first(e, "ticket").stream())
                .filter(ticket -> text(ticket, "indicator").filter("TL"::equals).isPresent())
                .map(AmadeusRecordConnector::time).flatMap(Optional::stream).findFirst().orElse(null);
    }

    private static Optional<String> time(Element ticket) {
        try {
            Optional<LocalDate> date = text(ticket, "date").map(d -> LocalDate.parse(d, DATE));
            Optional<LocalTime> time = text(ticket, "time").map(t -> LocalTime.parse(t, TIME));
            return date.map(d -> d + " " + time.map(t -> t + ":00").orElse("00:00:00"));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static String airlineLimits(Element reply) {
        String lines = AmadeusPnrReply.dataElements(reply).stream().flatMap(element -> {
            String name = AmadeusPnrReply.segmentName(element);
            if ("SSR".equals(name)) {
                return first(element, "ssr").filter(ssr -> text(ssr, "type").filter(ADVISE_TICKETING::equals)
                        .isPresent()).stream().flatMap(ssr -> all(ssr, "freeText").stream());
            }
            return AIRLINE_OPTIONS.contains(name) ? first(element, "optionElementInfo").stream()
                    .flatMap(info -> Stream.concat(all(info, "freetext").stream(), all(info, "freeText").stream()))
                    : Stream.<Element>empty();
        }).map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty()).collect(Collectors.joining("\n"));
        return lines.isEmpty() ? null : lines;
    }

    /**
     * Cancels the whole itinerary and ends the transaction in one stateless call: Amadeus keeps all of it or none.
     * Amadeus needs no record locator besides the PNR.
     */
    @Override
    public SupplierAnswer release(SupplierAccount account, String supplierPnr, String recordLocator) {
        if (supplierPnr == null || supplierPnr.isBlank()) {
            return new SupplierAnswer.Refused(null);
        }
        SoapReply reply;
        try {
            reply = client.stateless(account, CANCEL, AmadeusPnrReply.cancel(supplierPnr));
        } catch (AmadeusClient.SessionException e) {
            return new SupplierAnswer.Refused(e.getMessage());
        }
        return switch (reply) {
            case SoapReply.Answer answer -> released(answer, supplierPnr);
            // A fault answers the request instead of the PNR: nothing was kept.
            case SoapReply.Fault fault -> new SupplierAnswer.Refused(fault.text());
            case SoapReply.NoAnswer none -> none.mayHaveRun() ? new SupplierAnswer.Unknown(none.reason())
                    : new SupplierAnswer.Refused(null);
        };
    }

    private static SupplierAnswer released(SoapReply.Answer answer, String pnr) {
        Optional<Element> reply = AmadeusPnrReply.reply(answer.document());
        if (reply.isEmpty()) {
            return new SupplierAnswer.Unknown("answer without PNR_Reply");
        }
        Optional<String> error = AmadeusPnrReply.error(reply.get());
        if (error.isPresent()) {
            return new SupplierAnswer.Refused(error.get());
        }
        if (!AmadeusPnrReply.isPnr(reply.get(), pnr)) {
            return new SupplierAnswer.Unknown("the answer is about another PNR");
        }
        // Legacy took any reply of the PNR as released; flights still in it are not.
        if (!AmadeusPnrReply.itinerary(reply.get()).isEmpty()) {
            return new SupplierAnswer.Unknown("flights remain in the PNR");
        }
        return new SupplierAnswer.Voided(List.of());
    }
}
