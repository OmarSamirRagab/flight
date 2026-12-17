package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static com.odeysys.common.reissue.service.ReissueEligibilityServiceTest.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Book: what is refused before anything is saved, what is saved, and the lock after each outcome. */
class ReissueBookServiceTest {

    private final ReissueGuards guards = mock(ReissueGuards.class);
    private final ReissueHoldService holds = mock(ReissueHoldService.class);
    private final ReissueSearchService search = mock(ReissueSearchService.class);
    private final ReissueLockStore locks = mock(ReissueLockStore.class);
    private final ReissueHoldStore store = mock(ReissueHoldStore.class);
    private final ReissuePayStarter starter = mock(ReissuePayStarter.class);
    private final BookingPaymentEngine engine = mock(BookingPaymentEngine.class);
    private final WalletService wallet = mock(WalletService.class);
    private final ReissueTicketing ticketing = mock(ReissueTicketing.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final ReissueBookService service = new ReissueBookService(guards, holds, search, locks, store, starter,
            engine, wallet, ticketing, rates, mock(BookingTravellerRepository.class), JSON);

    private final BookingAgent agent = new BookingAgent(55, "AGN1", "Agency One", "BR1", "Branch", "70", "80", "64",
            "a@b.c", 70, 80, "corr-1", "ODY", "node1");
    private final Payer payer = new Payer(55, 2, "AGN1", "EGP", 1, 1, 2, "ODY", "S1", "node1");
    private final ReissueLockStore.Owner owner = new ReissueLockStore.Owner("55", "H1", false);
    private static ReissueBookService.Payment wallet() {
        return new ReissueBookService.Payment(PaymentMode.WALLET, BigDecimal.ZERO, true, null, null);
    }
    private ReissueBooking booking;
    private HeldOffer held;
    private StartedPayment payment;

    /** The held server copy: the search's offer O1 (3100 EGP), priced as search prices it. */
    static Graph heldGraph(ReissueBooking booking) {
        ExchangeRateService rates = mock(ExchangeRateService.class);
        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.of(new BigDecimal("50")));
        ReissueRepository repository = mock(ReissueRepository.class);
        when(repository.airports(any())).thenReturn(Map.of(
                "CAI", new ReissueRepository.AirportRow("CAI", "Cairo Intl", "Cairo", "Egypt", 1, 64),
                "DXB", new ReissueRepository.AirportRow("DXB", "Dubai Intl", "Dubai", "UAE", 2, 9)));
        PricingDataRepository data = mock(PricingDataRepository.class);
        when(data.airlines(any())).thenReturn(Map.of());
        PricingRuleRepository rules = mock(PricingRuleRepository.class);
        when(rules.activeRules()).thenReturn(List.of(ReissueSearchServiceTest.rule(4, "TravelportNdc", 100)));
        Graph graph = new ReissueOfferMapper(rates, repository, data).reshop(JSON.readValue(
                ReissueSearchServiceTest.RESHOP, ReissueWire.ReshopResponse.class), booking,
                ReissueFixtures.account("TravelportNdc", "http://x"), "EGP");
        graph = new ReissuePricer(rules).priced(ReissuePricer.withNegativeMarkup(graph, "EGP"),
                ReissueFixtures.actor());
        return ReissueHoldService.onlyOffer(graph, "O1", graph.offers().get("O1")).withTripType("RoundTrip");
    }

    @BeforeEach
    void setUp() {
        booking = ReissueFixtures.booking("TravelportNdc");
        held = new HeldOffer(REF, "55", "H1", heldGraph(booking), "R-2", "O1", true, ReissueSession.now() + 600);
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, true));
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held);
        when(search.supplierAccount(booking)).thenReturn(ReissueFixtures.account("TravelportNdc", "http://core"));
        when(rates.rate(any(), any(), any())).thenReturn(Optional.of(BigDecimal.ONE));
        when(wallet.canPay(eq(payer), any())).thenReturn(true);
        when(locks.markCommitting(REF, owner)).thenReturn(true);
        payment = new StartedPayment(1, "ODY-TR1", PaymentMode.WALLET, new PaymentAmounts(new BigDecimal("3100.00"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), new BookingTarget(900, 901,
                "ORD9", "NEW-1", new BigDecimal("3100.0"), LocalDate.of(2027, 3, 10), 55, 0, 12));
        when(starter.create(any(), eq(agent), any(), any(), eq(12), eq(payer), any(), any())).thenReturn(payment);
        when(store.delete("TKN")).thenReturn(true);
    }

    @SuppressWarnings("unchecked")
    private void walletRuns(TicketOutcome outcome) {
        when(ticketing.issue(any(ReissueTicketing.Order.class))).thenReturn(outcome);
        when(engine.payWithWallet(eq(payer), eq(payment), any())).thenAnswer(call -> new BookingPaymentEngine
                .WalletPayment(((Supplier<TicketOutcome>) call.getArgument(2)).get(), outcome.booked()));
    }

    private ReissueBookService.Placed book(ReissueBookService.Payment request) {
        return service.book(REF, "TKN", request, ReissueFixtures.actor(), agent, payer);
    }

    @Test
    void aConfirmedExchangePaidByTheWalletSavesTheChangesPriceFromTheHeldCopy() {
        walletRuns(TicketOutcome.booked("AIR1", "GDS1", null, List.of()));

        ReissueBookService.Placed placed = book(wallet());

        assertThat(placed).isEqualTo(new ReissueBookService.Placed("ORD9", "NEW-1", "ODY-TR1", null));
        ArgumentCaptor<HoldBookingRows> rows = ArgumentCaptor.forClass(HoldBookingRows.class);
        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        verify(starter).create(rows.capture(), eq(agent), eq(LocalDate.of(2027, 3, 10)), any(), eq(12), eq(payer),
                eq(PaymentMode.WALLET), amounts.capture());
        assertThat(amounts.getValue().payAmount()).isEqualByComparingTo("3100");
        Map<String, Object> book = rows.getValue().book();
        assertThat(book.get("IS_AUTO_REISSUE")).isEqualTo(1);
        assertThat((BigDecimal) book.get("TOTAL_ODEYSYS_FARE")).isEqualByComparingTo("3100");
        // Base -1500, tax 500 + penalty 2500, the 100 fee as service charge, the 1500 markup on the negative base.
        assertThat((BigDecimal) book.get("TOTAL_BASE_FARE")).isEqualByComparingTo("-1500");
        assertThat((BigDecimal) book.get("TOTAL_FEE_N_TAXES")).isEqualByComparingTo("3000");
        assertThat((BigDecimal) book.get("TOTAL_ODEYSYS_SERVICE_CHARGE")).isEqualByComparingTo("100");
        assertThat((BigDecimal) book.get("TOTAL_ODEYSYS_MARKUP")).isEqualByComparingTo("1500");
        assertThat(book.get("CURR_EXCHANGE_RATE")).isEqualTo(BigDecimal.valueOf(50.0));
        assertThat(rows.getValue().tripHashes()).isEmpty();
        assertThat(rows.getValue().passengers()).hasSize(2);
        assertThat(rows.getValue().segments()).hasSize(2);

        ArgumentCaptor<ReissueTicketing.Order> order = ArgumentCaptor.forClass(ReissueTicketing.Order.class);
        verify(ticketing).issue(order.capture());
        assertThat(order.getValue().responseId()).isEqualTo("R-2");
        assertThat(order.getValue().offerId()).isEqualTo("O1");
        assertThat(order.getValue().newOrderPk()).isEqualTo(900);
        assertThat(order.getValue().negative()).isTrue();
        assertThat(order.getValue().tripHashes()).hasSize(2);
        assertThat(order.getValue().travellers()).extracting(ReissueTicketing.Traveller::documentId)
                .containsExactly("P1", "P1");
        verify(store).delete("TKN");
        // The exchange handles the lock from here on.
        verify(locks, never()).release(any(), any());
        verify(locks, never()).unmarkCommitting(any(), any());
    }

    @Test
    void anUnknownOutcomeIsUnderProcessAndARefusalNamesItsReason() {
        walletRuns(TicketOutcome.unknown("TIMEOUT", "no answer"));
        assertThatThrownBy(() -> book(wallet())).isInstanceOf(BookingFailedException.class)
                .hasMessage(BookingPaymentEngine.MSG_UNDER_PROCESS);
        walletRuns(TicketOutcome.failed("EXCHANGE_NOT_APPLIED", "said no"));
        assertThatThrownBy(() -> book(wallet())).hasMessage("said no");
        verify(locks, never()).release(any(), any());
    }

    @Test
    void whatCannotBeBookedIsRefusedBeforeAnythingIsSaved() {
        Graph zero = held.selectedOffer();
        ReissueGraph.Offer offer = zero.offers().get("O1");
        ReissueGraph.Pricing p = offer.reissuePricing();
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held.withSelectedOffer(zero.withOffers(Map.of("O1",
                offer.withPricing(p.with(p.additionalTotalBaseAmount(), p.changeFee(), p.markup(),
                        new ReissueGraph.Money(new BigDecimal("-10"), "EGP"), p.passengerFareBreakdowns()))))));
        assertThatThrownBy(() -> book(wallet())).hasMessage(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held);

        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, false));
        assertThatThrownBy(() -> book(wallet())).hasMessage(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, true));

        when(search.supplierAccount(booking)).thenReturn(ReissueFixtures.account("TravelportNdc", "ftp://x"));
        assertThatThrownBy(() -> book(wallet())).hasMessage(ReissueMessages.CORE_NOT_CONFIGURED);
        when(search.supplierAccount(booking)).thenReturn(ReissueFixtures.account("TravelportNdc", "http://core"));

        when(wallet.canPay(eq(payer), any())).thenReturn(false);
        assertThatThrownBy(() -> book(wallet())).hasMessage(BookingPaymentEngine.MSG_WALLET);
        when(wallet.canPay(eq(payer), any())).thenReturn(true);

        assertThatThrownBy(() -> service.book(REF, "TKN", wallet(), ReissueFixtures.actor(), agent,
                new Payer(55, 2, "AGN1", "USD", 1, 1, 2, "ODY", "S1", "node1")))
                .hasMessage(ReissueBookService.MSG_AMOUNT);

        when(locks.markCommitting(REF, owner)).thenReturn(false);
        assertThatThrownBy(() -> book(wallet())).isInstanceOf(ConflictException.class)
                .hasMessage(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);

        verifyNoInteractions(starter, engine, store, ticketing);
    }

    @Test
    void anOfferThatCannotBeMappedFailsBeforeTheLock() {
        Graph graph = held.selectedOffer();
        when(holds.ownedHeldOffer(REF, "TKN", "55")).thenReturn(held.withSelectedOffer(graph.withTripType("")));
        assertThatThrownBy(() -> book(wallet())).isInstanceOf(InternalServerException.class);
        verify(locks, never()).markCommitting(any(), any());
        verifyNoInteractions(starter);
    }

    @Test
    void aSaveThatFailsGivesTheHoldBack() {
        when(starter.create(any(), any(), any(), any(), anyInt(), any(), any(), any()))
                .thenThrow(new IllegalStateException("db"));
        assertThatThrownBy(() -> book(wallet())).isInstanceOf(IllegalStateException.class);
        verify(locks).unmarkCommitting(REF, owner);
        verify(locks, never()).release(any(), any());
        verifyNoInteractions(engine);
    }

    @Test
    void aRepeatedRequestEndsUnchargedAndFreesTheBooking() {
        when(store.delete("TKN")).thenReturn(false);
        assertThatThrownBy(() -> book(wallet())).isInstanceOf(BookingFailedException.class)
                .hasMessage(BookingPaymentEngine.MSG_ERROR);
        verify(engine).abandon(payer, payment, ReissueBookService.MSG_ALREADY_USED);
        verify(engine, never()).payWithWallet(any(), any(), any());
        verify(locks).release(REF, owner);
    }

    @Test
    void aHoldThatRedisCouldNotDeleteKeepsTheCommitForARetry() {
        when(store.delete("TKN")).thenThrow(new IllegalStateException("redis down"));
        assertThatThrownBy(() -> book(wallet())).hasMessage(BookingPaymentEngine.MSG_ERROR);
        verify(engine).abandon(payer, payment, ReissueBookService.MSG_ALREADY_USED);
        verify(locks).unmarkCommitting(REF, owner);
        verify(locks, never()).release(any(), any());
    }

    @Test
    void aWalletThatCannotPayAnyMoreFreesTheBookingWithoutAnExchange() {
        when(engine.payWithWallet(eq(payer), eq(payment), any()))
                .thenThrow(new BookingFailedException(BookingPaymentEngine.MSG_WALLET, "ORD9", "NEW-1"));
        assertThatThrownBy(() -> book(wallet())).hasMessage(BookingPaymentEngine.MSG_WALLET);
        verify(locks).release(REF, owner);
        verifyNoInteractions(ticketing);
    }

    @Test
    void aBankPaymentOpensThePageAndLeavesTheExchangeToTheConfirmation() {
        ReissueBookService.Payment bank = new ReissueBookService.Payment(PaymentMode.BANQUE_MISR,
                new BigDecimal("2"), false, null, null);
        when(engine.bankAvailable(PaymentMode.BANQUE_MISR, "EGP")).thenReturn(true);
        when(ticketing.payload(any())).thenReturn("{payload}");
        BankGateway.Session session = mock(BankGateway.Session.class);
        when(engine.openBankPayment(any(), any(), any())).thenReturn(session);

        assertThat(book(bank).session()).isSameAs(session);
        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), eq(null), eq(null));
        assertThat(pending.getValue().flow()).isEqualTo(ReissueTicketing.FLOW);
        assertThat(pending.getValue().payload()).isEqualTo("{payload}");
        assertThat(pending.getValue().tripHashes()).isEmpty();
        verify(ticketing, never()).issue(any(ReissueTicketing.Order.class));
        verify(locks, never()).release(any(), any());

        when(engine.openBankPayment(any(), any(), any()))
                .thenThrow(new BookingFailedException(BookingPaymentEngine.MSG_PAYMENT_ERROR, "ORD9", "NEW-1"));
        assertThatThrownBy(() -> book(bank)).hasMessage(BookingPaymentEngine.MSG_PAYMENT_ERROR);
        verify(locks).release(REF, owner);

        when(engine.bankAvailable(PaymentMode.BANQUE_MISR, "EGP")).thenReturn(false);
        assertThatThrownBy(() -> book(bank)).hasMessage(ReissueBookService.MSG_BANK_NOT_AVAILABLE);
    }
}
