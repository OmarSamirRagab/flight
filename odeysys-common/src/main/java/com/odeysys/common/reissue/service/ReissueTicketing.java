package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.client.CoreServiceReissueClient.Answer;
import com.odeysys.common.reissue.client.CoreServiceReissueClient.Delivery;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * The exchange of a reissue (legacy {@code ReissueBookOperation} with {@code ReissueBookErrorHandler} and
 * {@code ReissueResponseMapper.mapBookResponseIntoBean}), for the wallet at once and for a bank payment once the bank
 * authorized it. Called once per payment and never retried; no timeout, as legacy, because a timed-out exchange may
 * still issue tickets.
 * <ul>
 *   <li>Before the call the booking is checked again (still booked, not reissued) and the lock must hold this hold;
 *       a bank payment can outlast the lock, which is then taken again.</li>
 *   <li>Confirmed: {@link ReissueCompletion} records it; the lock is released.</li>
 *   <li>Refused or never sent: nothing changed at the airline; the lock is released.</li>
 *   <li>Unknown: the lock stays committing without expiry, so nobody reissues the booking again until staff checked
 *       the airline; the payment engine records the booking as in progress with a note and charges nothing.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueTicketing implements BankTicketing {

    public static final String FLOW = "REISSUE";

    /** core-services codes after which nothing was exchanged. */
    private static final Set<String> NOT_APPLIED = Set.of("EXCHANGE_NOT_APPLIED", "FORM_OF_PAYMENT_UNAVAILABLE",
            CoreServiceReissueClient.SUPPLIER_REJECTED_EXCHANGE, CoreServiceReissueClient.EXCHANGE_NOT_PERMITTED,
            CoreServiceReissueClient.NO_EXCHANGE_OPTIONS_AVAILABLE, CoreServiceReissueClient.EXCHANGE_CONTEXT_EXPIRED,
            CoreServiceReissueClient.INVALID_EXCHANGE_CONTEXT, "BOOKING_NOT_FOUND");
    /** HTTP answers that mean the service gave up waiting, whatever the supplier did. */
    private static final Set<Integer> GAVE_UP = Set.of(408, 502, 503, 504);

    private final ReissueRepository repository;
    private final BookingActionsRepository actions;
    private final SupplierAccountRepository accounts;
    private final ReissueLockStore locks;
    private final CoreServiceReissueClient client;
    private final ReissueCompletion completion;
    private final JsonMapper jsonMapper;

    /** One traveller as the exchange's tickets are matched to it; {@code passengerNo} of the new booking. */
    public record Traveller(int passengerNo, String firstName, String lastName, String dob, String documentId) {}

    /**
     * Everything the exchange and its records need, kept with a bank payment (no secret: the credential is read when
     * the call is made).
     */
    public record Order(String oldBookingRef, String newBookingRef, long newOrderPk, String organization,
                        String supplierName, int credentialId, String lockUserId, String holdId, String responseId,
                        String offerId, List<Traveller> travellers, String recordData, boolean negative,
                        List<String> tripHashes, int userId, String correlationId) {}

    @Override
    public String flow() {
        return FLOW;
    }

    @Override
    public TicketOutcome issue(PendingBankPayment pending) {
        return issue(jsonMapper.readValue(pending.payload(), Order.class));
    }

    public String payload(Order order) {
        return jsonMapper.writeValueAsString(order);
    }

    public TicketOutcome issue(Order order) {
        ReissueLockStore.Owner owner = new ReissueLockStore.Owner(order.lockUserId(), order.holdId(), false);
        String refusal = recheck(order);
        if (refusal != null) {
            log.warn("[ReissueTicketing][issue] booking={} new={} not exchanged: {}", order.oldBookingRef(),
                    order.newBookingRef(), refusal);
            return TicketOutcome.failed("ERR", refusal);
        }
        if (!locks.holdCommitting(order.oldBookingRef(), owner)) {
            return TicketOutcome.failed("ERR", ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);
        }
        SupplierAccount account = account(order);
        if (account == null) {
            locks.release(order.oldBookingRef(), owner);
            return TicketOutcome.failed("ERR", ReissueMessages.NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION);
        }
        Answer<ReissueWire.ExchangeResult> answer = client.call(account, CoreServiceReissueClient.EXCHANGE_PATH,
                config -> new ReissueWire.ExchangeRequest(config.provider(), config.credential(), order.responseId(),
                        order.offerId()), ReissueWire.ExchangeResult.class, false, order.correlationId());
        TicketOutcome outcome = outcome(answer, order);
        switch (outcome.status()) {
            case BOOKED -> {
                completion.complete(order);
                locks.release(order.oldBookingRef(), owner);
            }
            case FAILED -> locks.release(order.oldBookingRef(), owner);
            case UNKNOWN -> {
                keepLocked(order, owner);
                log.error("[ReissueTicketing][issue] booking={} new={} EXCHANGE OUTCOME UNKNOWN ({} {}): check the "
                                + "airline before reissuing again; lock:REISSUE:{} kept until staff delete it",
                        order.oldBookingRef(), order.newBookingRef(), outcome.errorCode(), outcome.message(),
                        order.oldBookingRef());
            }
        }
        return outcome;
    }

    private void keepLocked(Order order, ReissueLockStore.Owner owner) {
        try {
            locks.keepCommitting(order.oldBookingRef(), owner);
        } catch (RuntimeException e) {
            log.error("[ReissueTicketing][keepLocked] booking={} lock not kept: it may be reissued again before staff "
                    + "checked the airline", order.oldBookingRef(), e);
        }
    }

    /** @return why the exchange may not be made, null when it may */
    private String recheck(Order order) {
        try {
            ReissueRepository.BookRow book = repository.book(order.oldBookingRef()).orElse(null);
            if (book == null || book.bookingStatus() != 2) {
                return "Only a booked booking can be reissued.";
            }
            if (actions.isAutoReissued(order.oldBookingRef())) {
                return "This booking has already been reissued, open the booking it was reissued into.";
            }
            return null;
        } catch (RuntimeException e) {
            log.error("[ReissueTicketing][recheck] booking={} not checked", order.oldBookingRef(), e);
            return ReissueMessages.SUPPLIER_CALL_FAILED;
        }
    }

    private SupplierAccount account(Order order) {
        try {
            if (!accounts.findAssignedCredentials(order.organization(), order.supplierName())
                    .contains(order.credentialId())) {
                return null;
            }
            return accounts.findAccount(order.credentialId()).orElse(null);
        } catch (RuntimeException e) {
            log.error("[ReissueTicketing][account] booking={} credential not read", order.oldBookingRef(), e);
            return null;
        }
    }

    /**
     * Refused, not configured or never connected: nothing was exchanged. Sent without a usable answer, or a code that
     * says money may have moved (already completed, partly applied, indeterminate): unknown.
     */
    static TicketOutcome outcome(Answer<ReissueWire.ExchangeResult> answer, Order order) {
        if (answer.ok()) {
            ReissueWire.ExchangeResult result = answer.body();
            if (result == null) {
                return TicketOutcome.unknown("ERR", "The exchange answered without a result");
            }
            return TicketOutcome.booked(result.pnr(), result.gdsPnr(), result.bookingToken(),
                    tickets(result, order.travellers()));
        }
        String message = answer.reason();
        if (answer.delivery() == Delivery.NOT_SENT || answer.delivery() == Delivery.NOT_CONNECTED) {
            return TicketOutcome.failed(answer.errorCode(), message);
        }
        if (answer.delivery() == Delivery.REFUSED) {
            String code = answer.errorCode();
            boolean named = !CoreServiceReissueClient.CORE_SERVICE_ERROR.equals(code);
            boolean moneyMayHaveMoved = code.startsWith("EXCHANGE_") && !NOT_APPLIED.contains(code);
            if (NOT_APPLIED.contains(code) || !moneyMayHaveMoved && !GAVE_UP.contains(answer.status())
                    && (answer.status() < 500 || named)) {
                return TicketOutcome.failed(code, message);
            }
        }
        return TicketOutcome.unknown(answer.errorCode(), "HTTP " + answer.status() + " " + answer.errorCode());
    }

    // ---------------------------------------------------------------- tickets

    private static final List<BiPredicate<ReissueWire.ExchangePassenger, Traveller>> PASSES = List.of(
            (s, t) -> s.travelDocument() != null && same(s.travelDocument().documentNumber(), t.documentId()),
            (s, t) -> sameName(s, t) && same(datePart(s.birthDate()), datePart(t.dob())),
            ReissueTicketing::sameName);

    /** Legacy {@code defineTickets}: by document, then name and birth date, then name; only a single match counts. */
    static List<TicketOutcome.Ticket> tickets(ReissueWire.ExchangeResult result, List<Traveller> travellers) {
        List<TicketOutcome.Ticket> tickets = new ArrayList<>();
        if (result.tickets() == null || result.passengersList() == null || travellers == null) {
            return tickets;
        }
        Map<String, ReissueWire.Ticket> unassigned = new LinkedHashMap<>();
        result.tickets().forEach((key, ticket) -> {
            if (ticket != null && result.passengersList().get(key) != null) {
                unassigned.put(key, ticket);
            }
        });
        Set<Traveller> ticketed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (BiPredicate<ReissueWire.ExchangePassenger, Traveller> pass : PASSES) {
            var it = unassigned.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                ReissueWire.ExchangePassenger supplier = result.passengersList().get(entry.getKey());
                List<Traveller> matches = travellers.stream().filter(t -> t != null && !ticketed.contains(t))
                        .filter(t -> pass.test(supplier, t)).limit(2).toList();
                if (matches.size() != 1) {
                    continue;
                }
                ticketed.add(matches.getFirst());
                tickets.add(new TicketOutcome.Ticket(matches.getFirst().passengerNo(), entry.getValue().ticketNumber(),
                        entry.getValue().carrierCode()));
                it.remove();
            }
        }
        return tickets;
    }

    private static boolean sameName(ReissueWire.ExchangePassenger s, Traveller t) {
        return s.name() != null && same(s.name().first(), t.firstName()) && same(s.name().last(), t.lastName());
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && !a.trim().isEmpty() && a.trim().equalsIgnoreCase(b.trim());
    }

    private static String datePart(String date) {
        return date == null || date.trim().length() < 10 ? null : date.trim().substring(0, 10);
    }
}
