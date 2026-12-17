package com.odeysys.common.bookingpayment.service;

import org.springframework.beans.factory.ObjectProvider;

import com.odeysys.common.bookingpayment.client.AgentMarkupRefunds;
import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.model.TransactionStatus;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository.StoredTransaction;
import com.odeysys.common.bookingpayment.repository.PendingBankPaymentStore;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.service.HoldBookingWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Pays a saved flight booking and has it ticketed: port of legacy {@code ProcessMakePaymentPortalImpl} and
 * {@code BankPaymentPortalServiceImpl}, for every flow that pays a booking. The flow saves its order and booking, starts
 * the payment ({@link BookingTransactionService#start}) and then uses one of:
 * <ul>
 *   <li>{@link #payWithWallet}: ticket, record, then debit, in legacy order: a failed booking was never charged, so there
 *       is nothing to refund;</li>
 *   <li>{@link #openBankPayment}, then {@link #confirmBankPayment} when the customer comes back: the bank is asked what
 *       it holds, the ticket is issued, then the money is captured, or released when the booking failed.</li>
 * </ul>
 * No database transaction is open during a supplier or bank call, and none of these calls is ever repeated.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingPaymentEngine {

    /** Legacy {@code Constants.WALLET_ERROR_MESSAGE}. */
    public static final String MSG_WALLET =
            "Wallet balance is less than Booking Amount or not credit agency or credit limit expired.";
    /** Legacy {@code Constants.ERROR_MESSAGE}. */
    public static final String MSG_ERROR = "Something went wrong. Please try again later!!";
    /** Legacy {@code AN_ERROR_OCCURRED_WHILE_TRYING_TO_PROCESS_PAYMENT}. */
    public static final String MSG_PAYMENT_ERROR = "an Error Occurred While Trying To Process Payment";
    public static final String MSG_UNDER_PROCESS = "Your booking is being processed";
    static final String MSG_ALREADY_HANDLED = "This booking was already paid or is no longer open for payment.";

    private final WalletService wallet;
    private final PaidBookingWriter writer;
    private final BookingTransactionRepository transactions;
    private final BankGateway bank;
    private final PendingBankPaymentStore pendingStore;
    /** Read when a payment is confirmed: a flow's ticketing may itself use this engine. */
    private final ObjectProvider<BankTicketing> ticketings;
    private final AgentMarkupRefunds markupRefunds;

    /** Legacy {@code synchronized (agencyCode.intern())}: one wallet booking at a time per agency on this server. */
    private final Map<String, ReentrantLock> walletLocks = new ConcurrentHashMap<>();

    /** @param paid the wallet was debited; false on a booked flight means staff must collect the money */
    public record WalletPayment(TicketOutcome outcome, boolean paid) {
    }

    /** @param outcome null when the payment had already been completed by an earlier confirmation */
    public record BankConfirmation(String orderId, String bookingRef, TicketOutcome outcome) {
    }

    /** Ends a started payment before anything was charged or the supplier was asked. */
    public void abandon(Payer payer, StartedPayment payment, String reason) {
        transactions.moveStatus(payment.transactionPk(), TransactionStatus.INITIATED, TransactionStatus.FAILED);
        recordNotAttempted(payer, payment, TicketOutcome.failed("ERR", reason));
    }

    // ---------------------------------------------------------------- wallet

    /**
     * Checks the balance again under the agency's lock, issues the ticket, records the outcome and debits the wallet of
     * a booked flight. An unknown outcome is not charged.
     *
     * @throws BookingFailedException 409 when the wallet cannot pay (the booking is recorded as failed), or when the
     *                                booking is no longer open (nothing is changed)
     */
    public WalletPayment payWithWallet(Payer payer, StartedPayment payment, Supplier<TicketOutcome> ticketing) {
        BookingTarget booking = payment.booking();
        ReentrantLock lock = walletLocks.computeIfAbsent(payer.organization(), key -> new ReentrantLock(true));
        lock.lock();
        try {
            if (!writer.isOpen(booking)) {
                transactions.moveStatus(payment.transactionPk(), TransactionStatus.INITIATED,
                        TransactionStatus.FAILED);
                throw failed(MSG_ALREADY_HANDLED, booking);
            }
            if (!canPay(payer, payment)) {
                abandon(payer, payment, MSG_WALLET);
                throw failed(MSG_WALLET, booking);
            }
            TicketOutcome outcome = issue(booking, ticketing);
            record(payer, payment, outcome);
            return new WalletPayment(outcome, outcome.booked() && debit(payer, payment));
        } finally {
            lock.unlock();
        }
    }

    /** A balance that cannot be read pays nothing. */
    private boolean canPay(Payer payer, StartedPayment payment) {
        try {
            return wallet.canPay(payer, payment.amounts().walletAmount());
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][canPay] {}", payer.organization(), e);
            return false;
        }
    }

    private boolean debit(Payer payer, StartedPayment payment) {
        try {
            wallet.debit(payer, payment);
            return true;
        } catch (RuntimeException e) {
            // The ticket exists: the booking stays booked, as legacy, and staff collects the money.
            log.error("[BookingPaymentEngine][debit] booking={} order={} is TICKETED BUT NOT PAID: {} of {} must be "
                            + "collected", payment.booking().bookingRef(), payment.booking().orderId(),
                    payment.amounts().walletAmount(), payer.organization(), e);
            transactions.moveStatus(payment.transactionPk(), TransactionStatus.INITIATED, TransactionStatus.FAILED);
            report(payment.booking(), "ticket issued, wallet not debited: " + e.getMessage());
            return false;
        }
    }

    // ---------------------------------------------------------------- bank

    /** Whether the bank can take this currency; check it before saving anything. */
    public boolean bankAvailable(PaymentMode mode, String currency) {
        return mode.isBank() && bank.available(mode, currency);
    }

    /**
     * Opens the bank's card page for a started payment and keeps what the confirmation needs. No session: the booking is
     * recorded as failed (nothing was charged).
     */
    public BankGateway.Session openBankPayment(PendingBankPayment pending, String returnUrl, String cancelUrl) {
        StartedPayment payment = pending.payment();
        BookingTarget booking = payment.booking();
        Optional<BankGateway.Session> session;
        try {
            session = bank.open(request(pending), booking.orderId(), returnUrl, cancelUrl);
            if (session.isPresent()) {
                pendingStore.save(pending);
                transactions.storeBankSession(payment.transactionPk(), session.get().sessionId(),
                        session.get().successIndicator());
                transactions.raiseBankStatus(payment.transactionPk(), TransactionStatus.BANK_SESSION_RETURNED);
            }
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][openBankPayment] booking={}", booking.bookingRef(), e);
            session = Optional.empty();
        }
        if (session.isEmpty()) {
            abandon(pending.payer(), payment, "The bank payment could not be started");
            throw failed(MSG_PAYMENT_ERROR, booking);
        }
        if (booking.openStatus() == BookingTarget.NOT_BOOKED) {
            writer.releaseTripHashes(booking);
        }
        return session.get();
    }

    /**
     * The customer came back from the bank. The browser only names the transaction and proves with
     * {@code resultIndicator} that the bank completed it; who pays, what, and how much come from the server, and whether
     * the money is there from the bank.
     *
     * @throws BookingFailedException 409, which the frontend shows as "could not confirm, do not pay again"
     */
    public BankConfirmation confirmBankPayment(Payer payer, String transactionId, String resultIndicator,
                                               String gatewayName) {
        PaymentMode mode = PaymentMode.ofGatewayName(gatewayName).orElse(null);
        StoredTransaction stored = transactionId == null || mode == null ? null
                : transactions.find(transactionId.trim(), payer.organization(), payer.userId()).orElse(null);
        if (stored == null || stored.gatewayId() != mode.gatewayId()) {
            log.warn("[BookingPaymentEngine][confirmBankPayment] user={} no such payment {} at {}", payer.userId(),
                    transactionId, gatewayName);
            throw new BookingFailedException(MSG_ERROR, null, null);
        }
        transactions.raiseBankStatus(stored.pk(), TransactionStatus.BANK_CONFIRM_REACHED);
        if (!completedAtBank(resultIndicator, stored)) {
            log.warn("[BookingPaymentEngine][confirmBankPayment] {} not completed at the bank",
                    stored.transactionId());
            throw failed(MSG_ERROR, stored);
        }
        if (stored.paymentStatus() == TransactionStatus.PAID) {
            return new BankConfirmation(stored.orderId(), stored.bookingRef(), null);
        }
        if (stored.paymentStatus() != TransactionStatus.INITIATED) {
            throw failed(stored.paymentStatus() == TransactionStatus.AUTHORIZED ? MSG_UNDER_PROCESS : MSG_ERROR,
                    stored);
        }
        // Read before the claim: when Redis does not answer nothing has changed and the confirmation can be repeated.
        PendingBankPayment pending = pendingStore.find(stored.transactionId()).orElse(null);
        if (pending == null) {
            log.error("[BookingPaymentEngine][confirmBankPayment] booking={} paid at the bank after its data expired, "
                    + "transaction {} must be released at the bank", stored.bookingRef(), stored.transactionId());
            throw failed(MSG_ERROR, stored);
        }
        if (!transactions.moveStatus(stored.pk(), TransactionStatus.INITIATED, TransactionStatus.AUTHORIZED)) {
            throw failed(MSG_UNDER_PROCESS, stored);
        }
        return complete(pending);
    }

    private static boolean completedAtBank(String resultIndicator, StoredTransaction stored) {
        String expected = stored.successIndicator();
        return notBlank(stored.bankSessionId()) && notBlank(expected) && resultIndicator != null
                && MessageDigest.isEqual(expected.trim().getBytes(StandardCharsets.UTF_8),
                resultIndicator.trim().getBytes(StandardCharsets.UTF_8));
    }

    /** Runs once per payment (the claim), from "authorized" to captured, released or reported. */
    private BankConfirmation complete(PendingBankPayment pending) {
        StartedPayment payment = pending.payment();
        BookingTarget booking = payment.booking();
        switch (verify(pending)) {
            case UNREACHABLE -> {
                // Nothing was done yet: give the claim back so the payment can be confirmed again.
                transactions.moveStatus(payment.transactionPk(), TransactionStatus.AUTHORIZED,
                        TransactionStatus.INITIATED);
                throw failed(MSG_ERROR, booking);
            }
            case NOT_AUTHORIZED -> {
                transactions.moveStatus(payment.transactionPk(), TransactionStatus.AUTHORIZED,
                        TransactionStatus.FAILED);
                recordNotAttempted(pending.payer(), payment,
                        TicketOutcome.failed("BANK", "The bank did not authorize the payment"));
                forget(payment);
                throw failed(MSG_ERROR, booking);
            }
            case WRONG_AMOUNT -> throw refuse(pending, "The bank authorized another amount", MSG_ERROR);
            case AUTHORIZED -> {
                // Goes on below.
            }
        }
        boolean open;
        try {
            open = writer.isOpen(booking);
            if (open) {
                writer.reserveTripHashes(booking, pending.tripHashes());
            }
        } catch (DuplicateKeyException e) {
            throw refuse(pending, HoldBookingWriter.MSG_DUPLICATE_BOOKING, HoldBookingWriter.MSG_DUPLICATE_BOOKING);
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][complete] {}", pending, e);
            throw refuse(pending, "The booking could not be checked", MSG_ERROR);
        }
        if (!open) {
            release(pending);
            forget(payment);
            throw failed(MSG_ALREADY_HANDLED, booking);
        }
        TicketOutcome outcome = issue(booking, () -> ticketings.orderedStream()
                .filter(t -> t.flow().equals(pending.flow())).findFirst()
                .map(t -> t.issue(pending))
                .orElseGet(() -> TicketOutcome.failed("ERR", "No ticketing for " + pending.flow())));
        record(pending.payer(), payment, outcome);
        switch (outcome.status()) {
            case BOOKED -> capture(pending);
            case FAILED -> release(pending);
            case UNKNOWN -> {
                transactions.storeBankResult(payment.transactionPk(), "BOOKING_UNKNOWN", null, null);
                report(booking, "booking outcome unknown, the card payment is neither captured nor released");
                log.error("[BookingPaymentEngine][complete] booking={} outcome unknown: transaction {} is still "
                        + "AUTHORIZED at the bank", booking.bookingRef(), payment.transactionId());
            }
        }
        forget(payment);
        if (outcome.status() == TicketOutcome.Status.UNKNOWN) {
            throw failed(MSG_UNDER_PROCESS, booking);
        }
        return new BankConfirmation(booking.orderId(), booking.bookingRef(), outcome);
    }

    /** The payment is settled whatever Redis answers: a failure here must not turn a paid booking into an error. */
    private void forget(StartedPayment payment) {
        try {
            pendingStore.delete(payment.transactionId());
        } catch (RuntimeException e) {
            log.warn("[BookingPaymentEngine][forget] {} stays in Redis until it expires", payment.transactionId(), e);
        }
    }

    private BankGateway.Authorization verify(PendingBankPayment pending) {
        try {
            return bank.verify(request(pending));
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][verify] {}", pending, e);
            return BankGateway.Authorization.UNREACHABLE;
        }
    }

    /** Gives the money back and records the booking as failed, without calling the supplier. */
    private BookingFailedException refuse(PendingBankPayment pending, String reason, String message) {
        recordNotAttempted(pending.payer(), pending.payment(), TicketOutcome.failed("BANK", reason));
        release(pending);
        forget(pending.payment());
        return failed(message, pending.payment().booking());
    }

    /** Takes the money of a ticketed booking. The booking stays booked whatever the bank answers, as legacy. */
    private void capture(PendingBankPayment pending) {
        StartedPayment payment = pending.payment();
        BankGateway.Settlement settlement = settle(pending, true);
        if (settlement.result() == BankGateway.Result.DONE) {
            finish(payment, settlement, TransactionStatus.PAID);
            try {
                wallet.audit(pending.payer(), payment, LocalDateTime.now());
            } catch (RuntimeException e) {
                log.error("[BookingPaymentEngine][capture] transaction {} captured but not audited",
                        payment.transactionId(), e);
            }
            refundAgentMarkup(pending);
            return;
        }
        boolean refused = settlement.result() == BankGateway.Result.REFUSED;
        finish(payment, settlement, refused ? TransactionStatus.FAILED : TransactionStatus.AUTHORIZED);
        report(payment.booking(), refused ? "ticket issued, the bank refused the capture"
                : "ticket issued, the result of the capture is unknown");
        log.error("[BookingPaymentEngine][capture] booking={} is TICKETED, capture of {} {}: {}",
                payment.booking().bookingRef(), payment.transactionId(), settlement.result(),
                settlement.orderStatus());
    }

    private void release(PendingBankPayment pending) {
        StartedPayment payment = pending.payment();
        BankGateway.Settlement settlement = settle(pending, false);
        if (settlement.result() == BankGateway.Result.DONE) {
            finish(payment, settlement, TransactionStatus.RELEASED);
            return;
        }
        boolean refused = settlement.result() == BankGateway.Result.REFUSED;
        finish(payment, settlement, refused ? TransactionStatus.FAILED : TransactionStatus.AUTHORIZED);
        report(payment.booking(), "booking failed, the card payment could not be released at the bank");
        log.error("[BookingPaymentEngine][release] booking={} failed but transaction {} may still be held at the "
                + "bank: {} {}", payment.booking().bookingRef(), payment.transactionId(), settlement.result(),
                settlement.orderStatus());
    }

    private BankGateway.Settlement settle(PendingBankPayment pending, boolean capture) {
        try {
            return capture ? bank.capture(request(pending)) : bank.release(request(pending));
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][settle] {} capture={}", pending, capture, e);
            return new BankGateway.Settlement(BankGateway.Result.UNKNOWN, null, null, null, List.of());
        }
    }

    private void finish(StartedPayment payment, BankGateway.Settlement settlement, int status) {
        try {
            Timestamp now = Timestamp.valueOf(LocalDateTime.now());
            for (int i = 0; i < settlement.calls().size(); i++) {
                BankGateway.Call call = settlement.calls().get(i);
                transactions.insertBankCall(payment.transactionId(), i + 1, call.requestType(), call.response(), now);
            }
            transactions.storeBankResult(payment.transactionPk(), settlement.orderStatus(),
                    settlement.authorizationCode(), settlement.receipt());
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][finish] bank answer of {} not kept", payment.transactionId(), e);
        }
        if (!transactions.moveStatus(payment.transactionPk(), TransactionStatus.AUTHORIZED, status)) {
            log.error("[BookingPaymentEngine][finish] transaction {} is no longer AUTHORIZED, expected to set {}",
                    payment.transactionId(), status);
        }
    }

    private void refundAgentMarkup(PendingBankPayment pending) {
        BigDecimal markup = pending.agentMarkup();
        if (markup == null || markup.signum() <= 0) {
            return;
        }
        String bookingRef = pending.payment().booking().bookingRef();
        try {
            markupRefunds.refund(pending.payer(), bookingRef, markup);
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][refundAgentMarkup] booking={} markup {} {} was charged to the card and "
                    + "must be given to {} by hand", bookingRef, markup, pending.payer().currency(),
                    pending.payer().organization(), e);
        }
    }

    private static BankGateway.Request request(PendingBankPayment pending) {
        StartedPayment payment = pending.payment();
        return new BankGateway.Request(payment.mode(), pending.payer().currency(), payment.transactionId(),
                payment.amounts().gatewayAmount());
    }

    // ---------------------------------------------------------------- shared steps

    /** A ticketing that throws may have reached the supplier, so it is unknown, never failed. */
    private static TicketOutcome issue(BookingTarget booking, Supplier<TicketOutcome> ticketing) {
        TicketOutcome outcome;
        try {
            outcome = ticketing.get();
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][issue] booking={}", booking.bookingRef(), e);
            outcome = TicketOutcome.unknown("ERR", "The booking call ended unexpectedly");
        }
        if (outcome.status() == TicketOutcome.Status.UNKNOWN) {
            log.error("[BookingPaymentEngine][issue] booking={} order={} OUTCOME UNKNOWN ({} {}): check the airline "
                    + "for a ticket", booking.bookingRef(), booking.orderId(), outcome.errorCode(), outcome.message());
        } else {
            log.info("[BookingPaymentEngine][issue] booking={} order={} {} pnr={} {}", booking.bookingRef(),
                    booking.orderId(), outcome.status(), outcome.pnr(), outcome.errorCode());
        }
        return outcome;
    }

    /**
     * The payment ended before the supplier was asked: a new booking failed, but a held one is still held at the airline
     * and can be paid again, so it only gets the note.
     */
    private void recordNotAttempted(Payer payer, StartedPayment payment, TicketOutcome reason) {
        if (payment.booking().openStatus() == BookingTarget.NOT_BOOKED) {
            record(payer, payment, reason);
        } else {
            report(payment.booking(), reason.message());
        }
    }

    private void record(Payer payer, StartedPayment payment, TicketOutcome outcome) {
        try {
            writer.record(payment, outcome, payer.instanceId(), LocalDateTime.now());
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][record] booking={} {} pnr={} gdsPnr={} tickets={} not fully recorded",
                    payment.booking().bookingRef(), outcome.status(), outcome.pnr(), outcome.gdsPnr(),
                    outcome.tickets(), e);
            try {
                writer.recordStatusOnly(payment, outcome, LocalDateTime.now());
            } catch (RuntimeException again) {
                log.error("[BookingPaymentEngine][record] booking={} status not recorded either",
                        payment.booking().bookingRef(), again);
            }
        }
    }

    private void report(BookingTarget booking, String reason) {
        try {
            writer.reportPaymentProblem(booking, reason, LocalDateTime.now());
        } catch (RuntimeException e) {
            log.error("[BookingPaymentEngine][report] booking={} note not written: {}", booking.bookingRef(), reason,
                    e);
        }
    }

    private static BookingFailedException failed(String message, BookingTarget booking) {
        return new BookingFailedException(message, booking.orderId(), booking.bookingRef());
    }

    private static BookingFailedException failed(String message, StoredTransaction stored) {
        return new BookingFailedException(message, stored.orderId(), stored.bookingRef());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
