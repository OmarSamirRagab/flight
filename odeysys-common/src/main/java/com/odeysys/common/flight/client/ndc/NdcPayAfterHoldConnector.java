package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.client.PayAfterHoldConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pay after hold through the NDC integration service: port of ttesb-tt {@code NDCPayAfterHold} V1
 * ({@code /api/FlightBooking/BookAfterHold}) and V2 ({@code /api/V2/FlightBooking/BookAfterHold}, with the e-mail
 * flag). Legacy treated every answer as ticketed; so does this port, the tickets placed by passenger name. Errors are
 * classified as {@link NdcBookConnector} does. {@code bspCommissionType} is null (BSP is Amadeus/Galileo only).
 */
@Slf4j
@Component
public class NdcPayAfterHoldConnector implements PayAfterHoldConnector {

    static final String PAY_V1_PATH = "/api/FlightBooking/BookAfterHold";
    static final String PAY_V2_PATH = "/api/V2/FlightBooking/BookAfterHold";

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record PayV1Request(String supplier, String credentialsSelector, String pnr, Object bspCommissionType,
                        String bookingToken, String gdsPNR, String surName) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record PayV2Request(String supplier, String credentialsSelector, String pnr, Object bspCommissionType,
                        String bookingToken, String gdsPNR, String surName, boolean sendEmailNotification) {
    }

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final NdcBookConnector errors;
    private final int minReadTimeoutMs;

    public NdcPayAfterHoldConnector(NdcSupplierCatalog catalog, NdcIntegrationClient client, NdcBookConnector errors,
                                    @Value("${odeysys.flight.book-read-timeout:180s}") Duration minReadTimeout) {
        this.catalog = catalog;
        this.client = client;
        this.errors = errors;
        this.minReadTimeoutMs = Math.toIntExact(minReadTimeout.toMillis());
    }

    @Override
    public boolean supports(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent();
    }

    @Override
    public TicketOutcome pay(SupplierAccount account, Call call) {
        Optional<String> url = account.credential("NDC_URL");
        NdcSupplierCatalog.NdcSupplier supplier = catalog.find(account.supplierName()).orElse(null);
        if (url.isEmpty() || supplier == null) {
            return TicketOutcome.failed("ERR", "Credential " + account.credentialId() + " has no NDC_URL");
        }
        String market = NdcShoppingConnector.market(supplier, account);
        boolean v2 = NdcHoldConnector.isV2(account.supplierName());
        Object request = v2
                ? new PayV2Request(supplier.serviceSupplier(), market, call.pnr(), null, call.bookingToken(),
                call.gdsPnr(), call.leadLastName(), call.sendEmailNotification())
                : new PayV1Request(supplier.serviceSupplier(), market, call.pnr(), null, call.bookingToken(),
                call.gdsPnr(), call.leadLastName());
        NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(url.get(),
                account.credential("X_API_KEY").orElse(""), account.credential("CLIENT_ID").orElse(""),
                account.connectTimeoutMs(), Math.max(account.readTimeoutMs(), minReadTimeoutMs));
        NdcBookApi.BookResponse response;
        try {
            response = client.post(endpoint, v2 ? PAY_V2_PATH : PAY_V1_PATH, request, NdcBookApi.BookResponse.class,
                    call.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return errors.error(e);
        } catch (JacksonException e) {
            return TicketOutcome.unknown("UNREADABLE", "Unreadable pay-after-hold answer: " + e.getOriginalMessage());
        }
        return TicketOutcome.booked(response.pnr(), response.gdsPnr(), response.bookingToken(),
                tickets(call.passengers(), response));
    }

    /** Legacy {@code defineTickets}: an answered passenger belongs to the first one left with the same name. */
    static List<TicketOutcome.Ticket> tickets(List<Passenger> passengers, NdcBookApi.BookResponse response) {
        List<TicketOutcome.Ticket> tickets = new ArrayList<>();
        if (response.tickets() == null || response.passengersList() == null) {
            return tickets;
        }
        Map<String, NdcBookApi.Passenger> left = new LinkedHashMap<>(response.passengersList());
        for (Passenger p : passengers) {
            String ref = left.entrySet().stream().filter(e -> e.getValue() != null && e.getValue().name() != null
                            && same(p.firstName(), e.getValue().name().first())
                            && same(p.lastName(), e.getValue().name().last()))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            if (ref == null) {
                continue;
            }
            left.remove(ref);
            NdcBookApi.Ticket ticket = response.tickets().get(ref);
            if (ticket != null && ticket.ticketNumber() != null && !ticket.ticketNumber().isBlank()) {
                tickets.add(new TicketOutcome.Ticket(p.no(), ticket.ticketNumber(), ticket.carrierCode()));
            }
        }
        return tickets;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }
}
