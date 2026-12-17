package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.client.AgentMarkupRefunds;
import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.client.BankGateway.Authorization;
import com.odeysys.common.bookingpayment.client.BankGateway.Result;
import com.odeysys.common.bookingpayment.client.BankGateway.Settlement;
import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository.StoredTransaction;
import com.odeysys.common.bookingpayment.repository.PendingBankPaymentStore;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.service.HoldBookingWriter;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookingPaymentEngineTest {

    private static final Payer PAYER = WalletServiceTest.PAYER;
    private static final TicketOutcome BOOKED = TicketOutcome.booked("PNR", "GDS", "tok", List.of());
    private static final TicketOutcome REFUSED = TicketOutcome.failed("NDC-1", "Fare expired");
    private static final TicketOutcome UNKNOWN = TicketOutcome.unknown("TIMEOUT", "Read timed out");
    private static final String MISR = "BANQUE MISR";

    private WalletService wallet;
    private PaidBookingWriter writer;
    private BookingTransactionRepository transactions;
    private BankGateway bank;
    private PendingBankPaymentStore store;
    private BankTicketing ticketing;
    private AgentMarkupRefunds refunds;
    private BookingPaymentEngine engine;

    @BeforeEach
    void setUp() {
        wallet = mock(WalletService.class);
        writer = mock(PaidBookingWriter.class);
        transactions = mock(BookingTransactionRepository.class);
        bank = mock(BankGateway.class);
        store = mock(PendingBankPaymentStore.class);
        ticketing = mock(BankTicketing.class);
        refunds = mock(AgentMarkupRefunds.class);
        when(ticketing.flow()).thenReturn("BOOK");
        when(writer.isOpen(any())).thenReturn(true);
        when(wallet.canPay(any(), any())).thenReturn(true);
        when(transactions.moveStatus(anyLong(), anyInt(), anyInt())).thenReturn(true);
        engine = new BookingPaymentEngine(wallet, writer, transactions, bank, store, ticketings(ticketing), refunds);
    }

    private static StartedPayment payment(PaymentMode mode, int openStatus) {
        return new StartedPayment(300, "ODY-TR1", mode, new PaymentAmounts(new BigDecimal("100"), new BigDecimal("2"),
                new BigDecimal("2"), BigDecimal.ZERO, new BigDecimal("112")), new BookingTarget(100, 200, "ORD",
                "REF", new BigDecimal("100"), LocalDate.of(2027, 1, 10), 7, openStatus, 42));
    }

    private static PendingBankPayment pending(int openStatus) {
        return new PendingBankPayment("BOOK", "{}", PAYER, payment(PaymentMode.BANQUE_MISR, openStatus),
                List.of("hash1"), new BigDecimal("10"));
    }

    private static Settlement settled(Result result) {
        return new Settlement(result, "STATE", "auth", "rcpt", List.of(new BankGateway.Call("Capture", "{}")));
    }

    private static void assertFailed(ThrowableAssert.ThrowingCallable call, String message) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BookingFailedException.class, e -> {
            assertThat(e.getHttpStatus()).isEqualTo(409);
            assertThat(e.getMessage()).isEqualTo(message);
            assertThat(e.getData()).isEqualTo(new BookingFailedException.Data("ORD", "REF"));
        });
    }

    private void stored(int status) {
        when(transactions.find("ODY-TR1", "AGN1", 7)).thenReturn(Optional.of(new StoredTransaction(300, "ODY-TR1",
                "ORD", "REF", 14, status, "SESSION1", "proof")));
        when(store.find("ODY-TR1")).thenReturn(Optional.of(pending(0)));
    }

    private BookingPaymentEngine.BankConfirmation confirm() {
        return engine.confirmBankPayment(PAYER, "ODY-TR1", "proof", MISR);
    }

    // ---------------------------------------------------------------- wallet

    @Test
    void theWalletIsDebitedAfterTheTicketIsRecorded() {
        StartedPayment payment = payment(PaymentMode.WALLET, 0);
        BookingPaymentEngine.WalletPayment result = engine.payWithWallet(PAYER, payment, () -> BOOKED);

        assertThat(result.paid()).isTrue();
        InOrder order = inOrder(writer, wallet);
        order.verify(wallet).canPay(PAYER, new BigDecimal("100"));
        order.verify(writer).record(eq(payment), eq(BOOKED), eq("node1"), any());
        order.verify(wallet).debit(PAYER, payment);
    }

    @Test
    void aFailedOrUnknownBookingIsNotCharged() {
        StartedPayment payment = payment(PaymentMode.WALLET, 0);
        assertThat(engine.payWithWallet(PAYER, payment, () -> REFUSED).paid()).isFalse();
        assertThat(engine.payWithWallet(PAYER, payment, () -> UNKNOWN).paid()).isFalse();
        verify(wallet, never()).debit(any(), any());
    }

    @Test
    void aTicketingThatThrowsIsUnknownNotFailed() {
        BookingPaymentEngine.WalletPayment result = engine.payWithWallet(PAYER, payment(PaymentMode.WALLET, 0),
                () -> {
                    throw new IllegalStateException("boom");
                });
        assertThat(result.outcome().status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        verify(wallet, never()).debit(any(), any());
    }

    @Test
    void anEmptyWalletFailsTheBookingWithoutCallingTheSupplier() {
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertFailed(() -> engine.payWithWallet(PAYER, payment(PaymentMode.WALLET, 0), () -> {
            throw new AssertionError("supplier called");
        }), BookingPaymentEngine.MSG_WALLET);
        ArgumentCaptor<TicketOutcome> outcome = ArgumentCaptor.forClass(TicketOutcome.class);
        verify(writer).record(any(), outcome.capture(), any(), any());
        assertThat(outcome.getValue().status()).isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void anEmptyWalletLeavesAHeldBookingOnHold() {
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertFailed(() -> engine.payWithWallet(PAYER, payment(PaymentMode.WALLET, 3), () -> BOOKED),
                BookingPaymentEngine.MSG_WALLET);
        verify(writer, never()).record(any(), any(), any(), any());
        verify(writer).reportPaymentProblem(any(), eq(BookingPaymentEngine.MSG_WALLET), any());
    }

    @Test
    void aBookingThatIsNoLongerOpenIsNeverSentToTheSupplier() {
        when(writer.isOpen(any())).thenReturn(false);
        assertFailed(() -> engine.payWithWallet(PAYER, payment(PaymentMode.WALLET, 3), () -> {
            throw new AssertionError("supplier called");
        }), BookingPaymentEngine.MSG_ALREADY_HANDLED);
        verify(writer, never()).record(any(), any(), any(), any());
        verify(wallet, never()).debit(any(), any());
    }

    @Test
    void aTicketWhoseDebitFailsStaysBookedAndIsReported() {
        doThrow(new WalletService.DebitRefusedException("no balance")).when(wallet).debit(any(), any());
        BookingPaymentEngine.WalletPayment result = engine.payWithWallet(PAYER, payment(PaymentMode.WALLET, 0),
                () -> BOOKED);
        assertThat(result.outcome().booked()).isTrue();
        assertThat(result.paid()).isFalse();
        verify(transactions).moveStatus(300, 4, 6);
        verify(writer).reportPaymentProblem(any(), contains("wallet not debited"), any());
    }

    @Test
    void anOutcomeThatCannotBeWrittenStillGetsItsStatusAndTheDebit() {
        doThrow(new IllegalStateException("db")).when(writer).record(any(), any(), any(), any());
        StartedPayment payment = payment(PaymentMode.WALLET, 0);
        assertThat(engine.payWithWallet(PAYER, payment, () -> BOOKED).paid()).isTrue();
        verify(writer).recordStatusOnly(eq(payment), eq(BOOKED), any());
    }

    // ---------------------------------------------------------------- opening the bank page

    @Test
    void anOpenedBankPageKeepsTheBookingAndFreesThePassengersMeanwhile() {
        BankGateway.Session session = new BankGateway.Session("M1", "SESSION1", "proof", "112.00", null);
        when(bank.open(any(), eq("ORD"), any(), any())).thenReturn(Optional.of(session));
        PendingBankPayment pending = pending(0);

        assertThat(engine.openBankPayment(pending, "https://f/r", null)).isSameAs(session);
        verify(store).save(pending);
        verify(transactions).storeBankSession(300, "SESSION1", "proof");
        verify(transactions).raiseBankStatus(300, 2);
        verify(writer).releaseTripHashes(pending.payment().booking());
        ArgumentCaptor<BankGateway.Request> request = ArgumentCaptor.forClass(BankGateway.Request.class);
        verify(bank).open(request.capture(), any(), any(), any());
        assertThat(request.getValue().amount()).isEqualByComparingTo("112");
    }

    @Test
    void aBankPageThatDoesNotOpenFailsTheBooking() {
        when(bank.open(any(), any(), any(), any())).thenReturn(Optional.empty());
        assertFailed(() -> engine.openBankPayment(pending(0), null, null), BookingPaymentEngine.MSG_PAYMENT_ERROR);
        verify(transactions).moveStatus(300, 4, 6);
        verify(writer).record(any(), any(), any(), any());
    }

    @Test
    void aBankPaymentThatCannotBeKeptIsNotOffered() {
        when(bank.open(any(), any(), any(), any())).thenReturn(Optional.of(
                new BankGateway.Session("M1", "S", "proof", "112.00", null)));
        doThrow(new IllegalStateException("redis")).when(store).save(any());
        assertFailed(() -> engine.openBankPayment(pending(0), null, null), BookingPaymentEngine.MSG_PAYMENT_ERROR);
    }

    // ---------------------------------------------------------------- confirming

    @Test
    void aConfirmedPaymentIsVerifiedTicketedRecordedThenCaptured() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(BOOKED);
        when(bank.capture(any())).thenReturn(settled(Result.DONE));

        BookingPaymentEngine.BankConfirmation result = confirm();

        assertThat(result.orderId()).isEqualTo("ORD");
        assertThat(result.bookingRef()).isEqualTo("REF");
        InOrder order = inOrder(transactions, bank, writer, ticketing, wallet, refunds, store);
        order.verify(transactions).raiseBankStatus(300, 3);
        order.verify(transactions).moveStatus(300, 4, 8);
        order.verify(bank).verify(any());
        order.verify(writer).reserveTripHashes(any(), eq(List.of("hash1")));
        order.verify(ticketing).issue(any());
        order.verify(writer).record(any(), eq(BOOKED), any(), any());
        order.verify(bank).capture(any());
        order.verify(transactions).moveStatus(300, 8, 5);
        order.verify(wallet).audit(eq(PAYER), any(), any());
        order.verify(refunds).refund(PAYER, "REF", new BigDecimal("10"));
        order.verify(store).delete("ODY-TR1");
        verify(wallet, never()).debit(any(), any());
        verify(bank, never()).release(any());
    }

    @Test
    void aBookingTheSupplierRefusedGivesTheMoneyBack() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(REFUSED);
        when(bank.release(any())).thenReturn(settled(Result.DONE));

        assertThat(confirm().outcome()).isEqualTo(REFUSED);
        verify(bank).release(any());
        verify(transactions).moveStatus(300, 8, 10);
        verify(bank, never()).capture(any());
        verify(wallet, never()).audit(any(), any(), any());
        verify(refunds, never()).refund(any(), any(), any());
    }

    @Test
    void aReleaseThatFailsIsReported() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(REFUSED);
        when(bank.release(any())).thenThrow(new IllegalStateException("net"));
        confirm();
        verify(transactions).moveStatus(300, 8, 8);
        verify(writer).reportPaymentProblem(any(), contains("could not be released"), any());
    }

    @Test
    void aRedisFailureAfterTheCaptureDoesNotFailAPaidBooking() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(BOOKED);
        when(bank.capture(any())).thenReturn(settled(Result.DONE));
        doThrow(new IllegalStateException("redis")).when(store).delete(any());

        assertThat(confirm().outcome().booked()).isTrue();
        verify(transactions).moveStatus(300, 8, 5);
    }

    @Test
    void anUnknownBookingIsNeitherCapturedNorReleased() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(UNKNOWN);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_UNDER_PROCESS);
        verify(bank, never()).capture(any());
        verify(bank, never()).release(any());
        verify(writer).reportPaymentProblem(any(), contains("neither captured nor released"), any());
    }

    @Test
    void aTicketedBookingWhoseCaptureIsRefusedOrUnknownStaysBookedAndIsReported() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(BOOKED);
        when(bank.capture(any())).thenReturn(settled(Result.REFUSED));
        assertThat(confirm().outcome().booked()).isTrue();
        verify(transactions).moveStatus(300, 8, 6);

        when(bank.capture(any())).thenReturn(settled(Result.UNKNOWN));
        confirm();
        verify(transactions).moveStatus(300, 8, 8);
        verify(writer, times(2)).reportPaymentProblem(any(), any(), any());
        verify(refunds, never()).refund(any(), any(), any());
        verify(bank, never()).release(any());
    }

    @Test
    void aWrongProofStopsBeforeAnythingHappens() {
        stored(4);
        assertFailed(() -> engine.confirmBankPayment(PAYER, "ODY-TR1", "guess", MISR),
                BookingPaymentEngine.MSG_ERROR);
        assertFailed(() -> engine.confirmBankPayment(PAYER, "ODY-TR1", null, MISR), BookingPaymentEngine.MSG_ERROR);
        verify(transactions, never()).moveStatus(anyLong(), anyInt(), anyInt());
        verify(ticketing, never()).issue(any());
    }

    @Test
    void aPaymentOfAnotherUserOrBankIsNotFound() {
        assertThatThrownBy(() -> engine.confirmBankPayment(PAYER, "OTHER", "proof", MISR))
                .isInstanceOfSatisfying(BookingFailedException.class, e -> assertThat(e.getData()).isNull());
        stored(4);
        assertThatThrownBy(() -> engine.confirmBankPayment(PAYER, "ODY-TR1", "proof", "CREDIT AGRICOLE"))
                .isInstanceOfSatisfying(BookingFailedException.class, e -> assertThat(e.getData()).isNull());
        assertThatThrownBy(() -> engine.confirmBankPayment(PAYER, "ODY-TR1", "proof", "cyberSource"))
                .isInstanceOf(BookingFailedException.class);
        verify(ticketing, never()).issue(any());
    }

    @Test
    void aSecondConfirmationNeverBooksAgain() {
        stored(5);
        assertThat(confirm().orderId()).isEqualTo("ORD");
        stored(8);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_UNDER_PROCESS);
        stored(10);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ERROR);
        stored(4);
        when(transactions.moveStatus(300, 4, 8)).thenReturn(false);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_UNDER_PROCESS);
        verify(ticketing, never()).issue(any());
        verify(bank, never()).capture(any());
    }

    @Test
    void anotherAuthorizedAmountIsGivenBackWithoutBooking() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.WRONG_AMOUNT);
        when(bank.release(any())).thenReturn(settled(Result.DONE));
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ERROR);
        verify(ticketing, never()).issue(any());
        verify(transactions).moveStatus(300, 8, 10);
    }

    @Test
    void aPaymentTheBankDoesNotHoldIsNotBooked() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.NOT_AUTHORIZED);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ERROR);
        verify(ticketing, never()).issue(any());
        verify(transactions).moveStatus(300, 8, 6);
        verify(bank, never()).release(any());
    }

    @Test
    void aBankThatDoesNotAnswerLeavesThePaymentToBeConfirmedAgain() {
        stored(4);
        when(bank.verify(any())).thenThrow(new IllegalStateException("net"));
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ERROR);
        verify(transactions).moveStatus(300, 8, 4);
        verify(writer, never()).record(any(), any(), any(), any());
        verify(store, never()).delete(any());
    }

    @Test
    void passengersBookedMeanwhileGetTheirMoneyBack() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(bank.release(any())).thenReturn(settled(Result.DONE));
        doThrow(new DuplicateKeyException("UQ_TRIP_HASH")).when(writer).reserveTripHashes(any(), any());
        assertFailed(this::confirm, HoldBookingWriter.MSG_DUPLICATE_BOOKING);
        verify(ticketing, never()).issue(any());
        verify(bank).release(any());
    }

    @Test
    void aBookingHandledMeanwhileIsReleasedNotOverwritten() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(bank.release(any())).thenReturn(settled(Result.DONE));
        when(writer.isOpen(any())).thenReturn(false);
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ALREADY_HANDLED);
        verify(writer, never()).record(any(), any(), any(), any());
        verify(bank).release(any());
    }

    @Test
    void aPaymentWhoseDataExpiredIsLeftForStaff() {
        stored(4);
        when(store.find("ODY-TR1")).thenReturn(Optional.empty());
        assertFailed(this::confirm, BookingPaymentEngine.MSG_ERROR);
        verify(transactions, never()).moveStatus(anyLong(), anyInt(), anyInt());
        verify(ticketing, never()).issue(any());
    }

    @Test
    void aMarkupRefundThatFailsDoesNotBreakTheBooking() {
        stored(4);
        when(bank.verify(any())).thenReturn(Authorization.AUTHORIZED);
        when(ticketing.issue(any())).thenReturn(BOOKED);
        when(bank.capture(any())).thenReturn(settled(Result.DONE));
        doThrow(new IllegalStateException("db")).when(refunds).refund(any(), any(), any());
        assertThat(confirm().outcome().booked()).isTrue();
    }

    @SuppressWarnings("unchecked")
    private static org.springframework.beans.factory.ObjectProvider<BankTicketing> ticketings(BankTicketing ticketing) {
        org.springframework.beans.factory.ObjectProvider<BankTicketing> provider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(call -> java.util.stream.Stream.of(ticketing));
        return provider;
    }
}
