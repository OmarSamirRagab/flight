package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.BookConnector;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Book and ticket through the NDC integration service: port of ttesb-tt {@code NDCBookingOperation} V1
 * ({@code refactor/operations}) and V2 ({@code v2/operations}). One call books and tickets, also for the GDS suppliers
 * of the service, so legacy's separate ticketing step (a no-op for them) is not needed. The chosen extras
 * go with it and {@code bspCommissionType} is null, as in {@link NdcHoldConnector}.
 * <p>
 * Stricter than legacy about what "failed" means, because the caller gives the money back: only a refusal of the
 * service or a connection that was never made is a failure. A timeout, a broken connection, a gateway error without a
 * reason or an answer without PNR and tickets is {@link TicketOutcome.Status#UNKNOWN}.
 */
@Slf4j
@Component
public class NdcBookConnector implements BookConnector {

    static final String BOOK_V1_PATH = "/api/FlightBooking/Book";
    static final String BOOK_V2_PATH = "/api/v2/FlightBooking/Book";

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final JsonMapper jsonMapper;
    private final int minReadTimeoutMs;

    /**
     * @param minReadTimeout legacy waited for ever; the credential's read timeout is made for searches, so a booking
     *                       waits at least this long before its outcome is given up as unknown
     */
    public NdcBookConnector(NdcSupplierCatalog catalog, NdcIntegrationClient client, JsonMapper jsonMapper,
                            @Value("${odeysys.flight.book-read-timeout:180s}") Duration minReadTimeout) {
        this.catalog = catalog;
        this.client = client;
        this.jsonMapper = jsonMapper;
        this.minReadTimeoutMs = Math.toIntExact(minReadTimeout.toMillis());
    }

    @Override
    public boolean supports(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent();
    }

    @Override
    public boolean supportsExtras(SupplierAccount account, SelectedExtras extras) {
        return NdcHoldConnector.canCarry(account.supplierName(), extras);
    }

    @Override
    public TicketOutcome book(SupplierAccount account, HoldConnector.HoldCall call) {
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return TicketOutcome.failed("ERR", "Credential " + account.credentialId() + " has no NDC_URL");
        }
        boolean v2 = NdcHoldConnector.isV2(account.supplierName());
        Object request = v2 ? NdcHoldConnector.v2Request(call) : v1Request(call);
        NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(url.get(),
                account.credential("X_API_KEY").orElse(""), account.credential("CLIENT_ID").orElse(""),
                account.connectTimeoutMs(), Math.max(account.readTimeoutMs(), minReadTimeoutMs));
        NdcBookApi.BookResponse response;
        try {
            response = client.post(endpoint, v2 ? BOOK_V2_PATH : BOOK_V1_PATH, request, NdcBookApi.BookResponse.class,
                    call.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return error(e);
        } catch (JacksonException e) {
            return TicketOutcome.unknown("UNREADABLE", "Unreadable booking answer: " + e.getOriginalMessage());
        }
        List<TicketOutcome.Ticket> tickets = tickets(call.passengers(), response);
        if (blank(response.pnr()) && blank(response.gdsPnr()) && tickets.isEmpty()) {
            return TicketOutcome.unknown("NO_PNR", "The booking answer has no PNR and no ticket");
        }
        return TicketOutcome.booked(response.pnr(), response.gdsPnr(), response.bookingToken(), tickets);
    }

    private static NdcBookApi.BookV1Request v1Request(HoldConnector.HoldCall call) {
        NdcHoldApi.HoldV1Request hold = NdcHoldConnector.v1Request(call);
        return new NdcBookApi.BookV1Request(hold.supplier(), hold.credentialsSelector(), hold.fareConfirmResponseId(),
                hold.passengersList(), hold.contactsList(), hold.selectedBundles(), hold.selectedOfferId(),
                hold.bspCommissionType());
    }

    /** Legacy {@code defineTickets}: an answered passenger belongs to the first one left with the same name. */
    static List<TicketOutcome.Ticket> tickets(List<PassengerInput> passengers, NdcBookApi.BookResponse response) {
        List<TicketOutcome.Ticket> tickets = new ArrayList<>();
        if (response.tickets() == null || response.passengersList() == null) {
            return tickets;
        }
        Map<String, NdcBookApi.Passenger> left = new LinkedHashMap<>(response.passengersList());
        for (int i = 0; i < passengers.size(); i++) {
            PassengerInput p = passengers.get(i);
            String ref = left.entrySet().stream().filter(e -> sameName(p, e.getValue())).map(Map.Entry::getKey)
                    .findFirst().orElse(null);
            if (ref == null) {
                continue;
            }
            left.remove(ref);
            NdcBookApi.Ticket ticket = response.tickets().get(ref);
            if (ticket != null && !blank(ticket.ticketNumber())) {
                tickets.add(new TicketOutcome.Ticket(i + 1, ticket.ticketNumber(), ticket.carrierCode()));
            }
        }
        return tickets;
    }

    private static boolean sameName(PassengerInput p, NdcBookApi.Passenger answered) {
        return answered != null && answered.name() != null && same(p.firstName(), answered.name().first())
                && same(p.lastName(), answered.name().last());
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    TicketOutcome error(NdcIntegrationClient.NdcCallException e) {
        if (e.status() == 0) {
            return neverSent(e) ? TicketOutcome.failed("ERR", e.getMessage())
                    : TicketOutcome.unknown("TIMEOUT", e.getMessage());
        }
        if (e.status() >= 200 && e.status() < 300) {
            return TicketOutcome.unknown("EMPTY", e.getMessage());
        }
        NdcSearchApi.ErrorBody body = null;
        try {
            body = blank(e.body()) ? null : jsonMapper.readValue(e.body(), NdcSearchApi.ErrorBody.class);
        } catch (RuntimeException unreadable) {
            log.warn("[NdcBookConnector][error] NDC {} with an unreadable body", e.status());
        }
        if (body != null && !blank(body.errorCode())) {
            log.info("[NdcBookConnector][error] NDC {} {}", e.status(), body.errorCode());
            return TicketOutcome.failed(body.errorCode(), NdcHoldConnector.bookingMessage(body));
        }
        // A 4xx without a reason was refused before booking; a bare 408 or 5xx may come from a proxy that gave up.
        return e.status() < 500 && e.status() != 408 ? TicketOutcome.failed("ERR", "NDC " + e.status())
                : TicketOutcome.unknown("ERR", "NDC " + e.status());
    }

    /** The connection was never made, so the service cannot have booked anything. */
    private static boolean neverSent(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof SocketTimeoutException && t.getMessage() != null
                    && t.getMessage().toLowerCase(Locale.ROOT).contains("connect timed out")) {
                return true;
            }
        }
        return false;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
