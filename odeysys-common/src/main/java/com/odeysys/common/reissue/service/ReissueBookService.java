package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.PaymentCalculator;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.service.BookingIds;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.HoldBookingRowsBuilder;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code POST /v2/reissue/{bookingRef}/book}: legacy {@code ReissueBookServiceBase.book} with the portal payment flow.
 * <ol>
 *   <li>Everything that can refuse is checked before anything is saved: the booking rules, the caller's current hold,
 *       a total above zero (a reissue never pays money back), the supplier set-up, the payment.</li>
 *   <li>The lock is marked committing (one commit per hold, the other app included).</li>
 *   <li>The new order and booking are saved with their payment rows; the held offer is used up, so a repeated request
 *       ends here uncharged.</li>
 *   <li>{@link BookingPaymentEngine} pays: the wallet is debited only for a confirmed exchange; a card is captured
 *       only for a confirmed exchange and released for a refused one. The exchange is {@link ReissueTicketing}.</li>
 * </ol>
 * Every amount is the held server copy's.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueBookService {

    static final String MSG_AMOUNT = "There is some Error While doing Payment. Please try again later.";
    static final String MSG_BANK_NOT_AVAILABLE = "The bank payment could not be started. Please try again later.";
    static final String MSG_ALREADY_USED = "This reissue offer was already used for a booking.";

    private final ReissueGuards guards;
    private final ReissueHoldService holds;
    private final ReissueSearchService search;
    private final ReissueLockStore locks;
    private final ReissueHoldStore store;
    private final ReissuePayStarter starter;
    private final BookingPaymentEngine engine;
    private final WalletService wallet;
    private final ReissueTicketing ticketing;
    private final ExchangeRateService exchangeRates;
    private final BookingTravellerRepository travellers;
    private final JsonMapper jsonMapper;

    /** @param surchargePercent bank charge % worked out on the server, 0 for the wallet */
    public record Payment(PaymentMode mode, BigDecimal surchargePercent, boolean sendEmail, String returnUrl,
                          String cancelUrl) {}

    /** @param session the bank page to open, null when the wallet paid */
    public record Placed(String orderId, String bookingRef, String transactionId, BankGateway.Session session) {}

    public Placed book(String bookingRef, String token, Payment request, ReissueActor actor, BookingAgent agent,
                       Payer payer) {
        log.info("[ReissueBookService][book] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        HeldOffer held = holds.ownedHeldOffer(bookingRef, token, actor.userId());
        Money total = ReissueHoldService.heldTotal(held);
        if (total.amount().signum() <= 0) {
            throw new ConflictException(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
        }
        if (!context.supplierCapable()) {
            throw new ConflictException(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        }
        ReissueBooking booking = context.booking();
        SupplierAccount account = search.supplierAccount(booking);
        if (CoreServiceReissueClient.config(account).isEmpty()) {
            throw new ConflictException(ReissueMessages.CORE_NOT_CONFIGURED);
        }
        PaymentAmounts amounts = PaymentCalculator.amounts(request.mode(), total.amount(), BigDecimal.ZERO,
                BigDecimal.ZERO, request.surchargePercent(), payer.bookingFrom(), payer.roundUpStatus(),
                payer.decimals());
        checkPayable(request, payer, total, amounts);
        LocalDateTime now = LocalDateTime.now();
        ReissueBookingRows.Mapped mapped = ReissueBookingRows.map(held.selectedOffer(), booking, account,
                new ReissueBookingRows.Context(agent,
                        HoldBookingRowsBuilder.orderId(agent, BookingIds.randomSuffix(now.toLocalDate())),
                        HoldBookingRowsBuilder.bookingRef(agent.bookingRefPrefix(), BookingIds.randomSuffix(now.toLocalDate())),
                        request.sendEmail(), exchangeRates.rate(total.currency(), "USD", null).orElse(BigDecimal.ZERO),
                        supplierRate(held.selectedOffer(), total.currency()), countryId(booking), now));

        ReissueLockStore.Owner owner = new ReissueLockStore.Owner(held.userId(), held.holdId(), false);
        if (!locks.markCommitting(bookingRef, owner)) {
            throw new ConflictException(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);
        }
        boolean holdSpent = false;
        boolean[] exchangeReached = {false};
        try {
            StartedPayment payment = starter.create(mapped.rows(), agent, mapped.firstTravelDate(),
                    Timestamp.valueOf(now), booking.pccId(), payer, request.mode(), amounts);
            Boolean deleted = deleteHold(token, payment);
            // Gone (expired or used) counts as spent, as legacy; an unreadable Redis may still hold it.
            holdSpent = deleted != null;
            if (!Boolean.TRUE.equals(deleted)) {
                engine.abandon(payer, payment, MSG_ALREADY_USED);
                throw failed(BookingPaymentEngine.MSG_ERROR, payment);
            }
            ReissueTicketing.Order order = order(booking, held, account, mapped, payment, agent, actor);
            if (request.mode().isBank()) {
                BankGateway.Session session = engine.openBankPayment(new PendingBankPayment(ReissueTicketing.FLOW,
                        ticketing.payload(order), payer, payment, List.of(), BigDecimal.ZERO), request.returnUrl(),
                        request.cancelUrl());
                // The lock stays committing: the exchange runs when the bank confirms.
                exchangeReached[0] = true;
                log.info("[ReissueBookService][book] booking={} new={} waits for the bank", bookingRef,
                        payment.booking().bookingRef());
                return placed(payment, session);
            }
            TicketOutcome outcome = engine.payWithWallet(payer, payment, () -> {
                exchangeReached[0] = true;
                return ticketing.issue(order);
            }).outcome();
            log.info("[ReissueBookService][book] booking={} new={} outcome={}", bookingRef,
                    payment.booking().bookingRef(), outcome.status());
            return switch (outcome.status()) {
                case BOOKED -> placed(payment, null);
                case UNKNOWN -> throw failed(BookingPaymentEngine.MSG_UNDER_PROCESS, payment);
                case FAILED -> throw failed(outcome.message() == null ? BookingPaymentEngine.MSG_ERROR
                        : outcome.message(), payment);
            };
        } finally {
            if (!exchangeReached[0]) {
                // Nothing reached the airline: free the booking, or let the same hold be committed again.
                if (holdSpent) {
                    locks.release(bookingRef, owner);
                } else {
                    locks.unmarkCommitting(bookingRef, owner);
                }
            }
        }
    }

    /** Amount, currency, bank and wallet balance, before anything is saved. */
    private void checkPayable(Payment request, Payer payer, Money total, PaymentAmounts amounts) {
        if (amounts.payAmount().signum() <= 0 || total.currency() == null
                || !total.currency().equalsIgnoreCase(payer.currency())) {
            log.error("[ReissueBookService][checkPayable] {} cannot pay {} {}", payer.organization(),
                    amounts.payAmount(), total.currency());
            throw new BookingFailedException(MSG_AMOUNT, null, null);
        }
        if (request.mode().isBank()) {
            if (!engine.bankAvailable(request.mode(), payer.currency())) {
                throw LegacyApiException.badRequest(MSG_BANK_NOT_AVAILABLE);
            }
        } else if (!wallet.canPay(payer, amounts.walletAmount())) {
            throw new BookingFailedException(BookingPaymentEngine.MSG_WALLET, null, null);
        }
    }

    /** The one request that deletes the held offer goes on; null when Redis did not answer. */
    private Boolean deleteHold(String token, StartedPayment payment) {
        try {
            return store.delete(token);
        } catch (RuntimeException e) {
            log.error("[ReissueBookService][deleteHold] booking={} held offer not deleted",
                    payment.booking().bookingRef(), e);
            return null;
        }
    }

    private ReissueTicketing.Order order(ReissueBooking booking, HeldOffer held, SupplierAccount account,
                                         ReissueBookingRows.Mapped mapped, StartedPayment payment, BookingAgent agent,
                                         ReissueActor actor) {
        Graph graph = held.selectedOffer();
        Metadata state = ReissueHoldService.single(graph).metadata();
        List<ReissueTicketing.Traveller> list = new ArrayList<>();
        List<PassengerInput> inputs = mapped.passengers();
        for (int i = 0; i < inputs.size(); i++) {
            PassengerInput p = inputs.get(i);
            list.add(new ReissueTicketing.Traveller(i + 1, p.firstName(), p.lastName(),
                    p.dob() == null ? null : p.dob().toString(), p.document() == null ? null : p.document().id()));
        }
        String organization = booking.book().agencyId() != null && !booking.book().agencyId().isBlank()
                ? booking.book().agencyId() : booking.book().branchId();
        return new ReissueTicketing.Order(booking.bookingRef(), payment.booking().bookingRef(),
                payment.booking().orderPk(), organization, account.supplierName(), account.credentialId(),
                held.userId(), held.holdId(), state == null ? null : state.responseId(),
                state == null ? null : state.offerId(), list, jsonMapper.writeValueAsString(graph),
                ReissuePricer.hasNegativeComponent(graph), mapped.tripHashes(), agent.userId(),
                actor.correlationId());
    }

    private BigDecimal supplierRate(Graph graph, String currency) {
        Metadata state = ReissueHoldService.single(graph).metadata();
        String supplierCurrency = state == null || state.supplierPrices() == null
                || state.supplierPrices().reissuePricing() == null
                || state.supplierPrices().reissuePricing().totalPayable() == null ? currency
                : state.supplierPrices().reissuePricing().totalPayable().currency();
        return exchangeRates.rate(currency, supplierCurrency, null).orElse(BigDecimal.ZERO);
    }

    private String countryId(ReissueBooking booking) {
        String nationality = booking.passengers().getFirst().nationality();
        return nationality == null ? null : travellers.findCountryId(nationality).map(String::valueOf).orElse(null);
    }

    private static Placed placed(StartedPayment payment, BankGateway.Session session) {
        return new Placed(payment.booking().orderId(), payment.booking().bookingRef(), payment.transactionId(),
                session);
    }

    private static BookingFailedException failed(String message, StartedPayment payment) {
        return new BookingFailedException(message, payment.booking().orderId(), payment.booking().bookingRef());
    }
}
