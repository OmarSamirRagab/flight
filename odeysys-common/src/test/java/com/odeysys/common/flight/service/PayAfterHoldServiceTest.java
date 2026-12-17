package com.odeysys.common.flight.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.client.PayAfterHoldConnector;
import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.repository.HeldBookingRepository.Book;
import com.odeysys.common.flight.repository.PayAfterHoldQuoteStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayAfterHoldServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN1", 7,
            "EGP", "corr", "67", 1, 2);
    private static final Payer PAYER = new Payer(7, 3, "AGN1", "EGP", 1, 1, 2, "ODY", "sess", "node1");
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1, 1,
            Map.of());

    private HeldBookingRepository repository;
    private SupplierAccountRepository accounts;
    private PayAfterHoldConnector connector;
    private OfferPricer pricer;
    private PayAfterHoldQuoteStore quotes;
    private PayAfterHoldStarter starter;
    private WalletService wallet;
    private BookingPaymentEngine engine;
    private PayAfterHoldService service;

    static Book book(int status, LocalDateTime lastTicketing, String supplier) {
        return new Book(200, "REF", "ORD", 100, "AGN1", status, 1, supplier, "EGP", "EGP", BigDecimal.ONE,
                new BigDecimal("100"), new BigDecimal("20"), new BigDecimal("120"), new BigDecimal("128"),
                new BigDecimal("10"), new BigDecimal("4"), new BigDecimal("2"), new BigDecimal("7"),
                new BigDecimal("5"), lastTicketing, "btok", "ndctok", true, false, false, 42, 0,
                new BigDecimal("120"), "RP", 7);
    }

    static List<HeldBookingRepository.Segment> segments() {
        return List.of(new HeldBookingRepository.Segment(1, "CAI", "JED", LocalDateTime.of(2027, 1, 10, 0, 0), 1,
                "XY", "XY", "XY", "APNR", "GPNR", 0, new BigDecimal("100"), new BigDecimal("20"), BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    static List<HeldBookingRepository.Leg> legs() {
        return List.of(new HeldBookingRepository.Leg(1, 1, "CAI", "JED", "2027-01-10", "08:00:00", "2027-01-10",
                "10:00:00", "XY", "100", "", "", "2h 0m", null, "K", "Y"));
    }

    static List<HeldBookingRepository.Passenger> passengers() {
        return List.of(new HeldBookingRepository.Passenger(1, 0, "Omar", "Samir", true));
    }

    @BeforeEach
    void setUp() {
        repository = mock(HeldBookingRepository.class);
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, null, "AJet")));
        when(repository.findSegments(200)).thenReturn(segments());
        when(repository.findLegs(200)).thenReturn(legs());
        when(repository.findPassengers(200)).thenReturn(passengers());
        when(repository.findExtrasTotal(200)).thenReturn(BigDecimal.ZERO);
        accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(ACCOUNT));
        connector = mock(PayAfterHoldConnector.class);
        when(connector.supports(ACCOUNT)).thenReturn(true);
        pricer = mock(OfferPricer.class);
        when(pricer.price(any(), any())).thenAnswer(call -> List.<FlightOffer>of(((List<FlightOffer>) call
                .getArgument(0)).getFirst().withPricing(new FlightOffer.Pricing(Map.of(), new BigDecimal("15"),
                new BigDecimal("4"), new BigDecimal("2"), new BigDecimal("137"), new BigDecimal("7"), null))));
        quotes = mock(PayAfterHoldQuoteStore.class);
        when(quotes.save(any())).thenReturn("QTOK");
        when(quotes.use("QTOK", "AGN1", 7)).thenReturn(true);
        starter = mock(PayAfterHoldStarter.class);
        when(starter.start(any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> new StartedPayment(300,
                "ODY-TR1", call.getArgument(4), call.getArgument(5), new BookingTarget(100, 200, "ORD", "REF",
                BigDecimal.TEN, null, 7, 3, 42)));
        wallet = mock(WalletService.class);
        when(wallet.canPay(any(), any())).thenReturn(true);
        engine = mock(BookingPaymentEngine.class);
        when(engine.bankAvailable(any(), any())).thenReturn(true);
        service = new PayAfterHoldService(repository, accounts, List.of(connector), new NdcSupplierCatalog(), pricer,
                quotes, starter, wallet, engine, JSON);
    }

    private PayAfterHoldQuoteStore.Quote storedQuote() {
        ArgumentCaptor<PayAfterHoldQuoteStore.Quote> quote = ArgumentCaptor.forClass(PayAfterHoldQuoteStore.Quote.class);
        verify(quotes).save(quote.capture());
        return quote.getValue();
    }

    private void quoted() {
        service.quote(SEARCHER, 200);
        PayAfterHoldQuoteStore.Quote quote = storedQuote();
        when(quotes.find("QTOK", "AGN1", 7)).thenReturn(Optional.of(quote));
    }

    @Test
    void theHeldBookingIsPricedAgainAndTheNewPriceKeptOnTheServer() {
        PayAfterHoldService.Quote quote = service.quote(SEARCHER, 200);

        assertThat(quote.tripType()).isEqualTo(TripType.ONE_WAY);
        assertThat(quote.token()).isEqualTo("QTOK");
        // stored: odeysys 128 + discount 4
        assertThat(quote.stored().pricing().sellingPrice()).isEqualByComparingTo("132");
        assertThat(quote.repriced().pricing().sellingPrice()).isEqualByComparingTo("137");
        PayAfterHoldQuoteStore.Quote kept = storedQuote();
        assertThat(kept.flightBookId()).isEqualTo(200);
        assertThat(kept.agentMarkup()).isEqualByComparingTo("5");
        assertThat(kept.offer().pricing().sellingPrice()).isEqualByComparingTo("137");
        FlightOffer stored = quote.stored();
        assertThat(stored.price().total()).isEqualByComparingTo("120");
        assertThat(stored.paxFares()).hasSize(1);
        assertThat(stored.journeys().getFirst().segments().getFirst().departure())
                .isEqualTo(LocalDateTime.of(2027, 1, 10, 8, 0));
        assertThat(stored.journeys().getFirst().segments().getFirst().flightMinutes()).isEqualTo(120);
        assertThat(stored.credentialId()).isEqualTo(42);
    }

    @Test
    void anotherAgencysBookingIsUnauthorized() {
        when(repository.findBook(200)).thenReturn(Optional.of(new Book(200, "REF", "ORD", 100, "OTHER", 3, 1, "AJet",
                "EGP", "EGP", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null,
                false, false, false, 42, 0, BigDecimal.ONE, null, 7)));
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).isInstanceOfSatisfying(
                LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        when(repository.findBook(201)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.quote(SEARCHER, 201)).isInstanceOf(LegacyErrorModelException.class);
    }

    @Test
    void onlyAHoldWithinItsTicketingTimeOfASupportedSupplierIsQuoted() {
        when(repository.findBook(200)).thenReturn(Optional.of(book(2, null, "AJet")));
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).isInstanceOf(LegacyApiException.class)
                .hasMessage(PayAfterHoldService.MSG_ALREADY_PAID);
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, LocalDateTime.now().minusMinutes(1), "AJet")));
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).hasMessage(PayAfterHoldService.MSG_TICKETING_TIME);
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, null, "Amadeus")));
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).hasMessage(PayAfterHoldService.MSG_NOT_SUPPORTED);
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, null, "NDCGal")));
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).hasMessage(PayAfterHoldService.MSG_NOT_SUPPORTED);
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, null, "AJet")));
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of());
        assertThatThrownBy(() -> service.quote(SEARCHER, 200)).hasMessage(PayAfterHoldService.MSG_NOT_VALID_PCC);
        verify(quotes, never()).save(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theWalletPaysTheQuotedPriceAndTheSupplierTicketsTheHold() {
        quoted();
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.booked("APNR", "GPNR", null, List.of()), true));

        PayAfterHoldService.Paid paid = service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET,
                BigDecimal.ZERO, null, null);

        assertThat(paid).isEqualTo(new PayAfterHoldService.Paid("ORD", "REF", "ODY-TR1", null));
        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        verify(starter).start(eq(PAYER), any(), any(), eq(new BigDecimal("5")), eq(PaymentMode.WALLET),
                amounts.capture(), eq(BigDecimal.ZERO));
        // new selling 137 - discount 4
        assertThat(amounts.getValue().payAmount()).isEqualByComparingTo("133");
        ArgumentCaptor<Supplier<TicketOutcome>> ticketing = ArgumentCaptor.forClass(Supplier.class);
        verify(engine).payWithWallet(eq(PAYER), any(), ticketing.capture());
        when(connector.pay(any(), any())).thenReturn(TicketOutcome.booked(null, null, null, List.of()));
        ticketing.getValue().get();
        verify(connector).pay(eq(ACCOUNT), org.mockito.ArgumentMatchers.argThat(c -> "APNR".equals(c.pnr())
                && "GPNR".equals(c.gdsPnr()) && "btok".equals(c.bookingToken()) && "Samir".equals(c.leadLastName())
                && c.sendEmailNotification() && c.passengers().size() == 1));
    }

    @Test
    void aBankPaymentWaitsWithTheOrderAndNoTripHashes() {
        quoted();
        when(engine.openBankPayment(any(), any(), any())).thenReturn(new BankGateway.Session("M", "S", "p", "1",
                null));
        service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.BANQUE_MISR, new BigDecimal("2"), null, null);
        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), any(), any());
        assertThat(pending.getValue().flow()).isEqualTo(PayAfterHoldService.FLOW);
        assertThat(pending.getValue().tripHashes()).isEmpty();
        assertThat(pending.getValue().agentMarkup()).isEqualByComparingTo("5");

        PendingBankPayment read = JSON.readValue(JSON.writeValueAsString(pending.getValue()),
                PendingBankPayment.class);
        when(connector.pay(any(), any())).thenReturn(TicketOutcome.booked(null, null, null, List.of()));
        assertThat(service.issue(read).booked()).isTrue();
    }

    @Test
    void aQuoteIsUsedOnceAndOnlyForItsBooking() {
        quoted();
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 201, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(401));
        when(quotes.use("QTOK", "AGN1", 7)).thenReturn(false);
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).isInstanceOf(BookingFailedException.class);
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "UNKNOWN", 200, PaymentMode.WALLET, BigDecimal.ZERO,
                null, null)).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(410));
        verify(starter, never()).start(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aBookingPaidMeanwhileOrAnEmptyWalletIsRefusedBeforeAnythingIsSaved() {
        quoted();
        when(repository.findBook(200)).thenReturn(Optional.of(book(2, null, "AJet")));
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).isInstanceOfSatisfying(BookingFailedException.class, e -> {
            assertThat(e.getMessage()).isEqualTo(PayAfterHoldService.MSG_ALREADY_PAID);
            assertThat(e.getData()).isEqualTo(new BookingFailedException.Data("ORD", "REF"));
        });
        when(repository.findBook(200)).thenReturn(Optional.of(book(3, null, "AJet")));
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).hasMessage(BookingPaymentEngine.MSG_WALLET);
        verify(quotes, never()).use(any(), any(), anyLongInt());
        verify(starter, never()).start(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aFailedOrUnknownTicketingAnswers409WithTheOrder() {
        quoted();
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.failed("E", "Hold expired"), false));
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).isInstanceOfSatisfying(BookingFailedException.class, e -> {
            assertThat(e.getMessage()).isEqualTo("Hold expired");
            assertThat(e.getData().orderId()).isEqualTo("ORD");
        });
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.unknown("T", "timeout"), false));
        assertThatThrownBy(() -> service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null,
                null)).hasMessage(BookingPaymentEngine.MSG_UNDER_PROCESS);
    }

    private static int anyLongInt() {
        return org.mockito.ArgumentMatchers.anyInt();
    }

    @SuppressWarnings("unused")
    private static long unused() {
        return anyLong();
    }

    @Test
    void theExtrasOfTheHoldArePaidWithIt() {
        quoted();
        when(repository.findExtrasTotal(200)).thenReturn(new BigDecimal("30.50"));
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.booked("APNR", "GPNR", null, List.of()), true));
        service.pay(SEARCHER, PAYER, "QTOK", 200, PaymentMode.WALLET, BigDecimal.ZERO, null, null);
        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        verify(starter).start(any(), any(), any(), any(), any(), amounts.capture(), eq(new BigDecimal("30.50")));
        assertThat(amounts.getValue().payAmount()).isEqualByComparingTo("163.50");
    }

    // ---------------------------------------------------------------- transfer PNR: another agency pays

    private static final FlightSearchService.Searcher TARGET = new FlightSearchService.Searcher(11, 12, "AGN2", 8,
            "EGP", "corr", "67", 1, 2);
    private static final Payer TARGET_PAYER = new Payer(8, 3, "AGN2", "EGP", 1, 1, 2, "ODY", "sess2", "node1");

    private PayAfterHoldService.Start transferStart() {
        PayAfterHoldService.Start start = mock(PayAfterHoldService.Start.class);
        when(start.start(any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> new StartedPayment(301,
                "ODY-TR2", call.getArgument(4), call.getArgument(5), new BookingTarget(100, 200, "ORD", "REF",
                BigDecimal.TEN, null, 8, 3, 42)));
        PayAfterHoldQuoteStore.Quote quote = new PayAfterHoldQuoteStore.Quote(8, "AGN2", 200,
                storedQuote(TARGET), BigDecimal.ZERO);
        when(quotes.find("TTOK", "AGN2", 8)).thenReturn(Optional.of(quote));
        when(quotes.use("TTOK", "AGN2", 8)).thenReturn(true);
        return start;
    }

    private FlightOffer storedQuote(FlightSearchService.Searcher searcher) {
        service.quoteBook(searcher, book(3, null, "AJet"), BigDecimal.ZERO, () -> new IllegalStateException("pcc"));
        ArgumentCaptor<PayAfterHoldQuoteStore.Quote> saved = ArgumentCaptor.forClass(PayAfterHoldQuoteStore.Quote.class);
        verify(quotes, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        PayAfterHoldQuoteStore.Quote last = saved.getValue();
        assertThat(last.agencyCode()).isEqualTo("AGN2");
        assertThat(last.userId()).isEqualTo(8);
        assertThat(last.agentMarkup()).isEqualByComparingTo("0");
        return last.offer();
    }

    @Test
    void anotherAgencyPaysTheQuotedHoldFromItsOwnWalletWithoutAgentMarkup() {
        PayAfterHoldService.Start start = transferStart();
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.booked("APNR", "GPNR", null, List.of()), true));

        PayAfterHoldService.Paid paid = service.payQuoted(TARGET, TARGET_PAYER, "TTOK", 200, PaymentMode.WALLET,
                BigDecimal.ZERO, null, null, start);

        assertThat(paid.transactionId()).isEqualTo("ODY-TR2");
        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        verify(start).start(eq(TARGET_PAYER), any(), any(), eq(BigDecimal.ZERO), eq(PaymentMode.WALLET),
                amounts.capture(), eq(BigDecimal.ZERO));
        // 137 - discount 4, no agent markup
        assertThat(amounts.getValue().payAmount()).isEqualByComparingTo("133");
        verify(engine).payWithWallet(eq(TARGET_PAYER), any(), any());
        verify(wallet).canPay(eq(TARGET_PAYER), any());
        verify(starter, never()).start(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aTransferThatCannotBePaidStartsNothing() {
        PayAfterHoldService.Start start = transferStart();
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.payQuoted(TARGET, TARGET_PAYER, "TTOK", 200, PaymentMode.WALLET,
                BigDecimal.ZERO, null, null, start)).hasMessage(BookingPaymentEngine.MSG_WALLET);
        when(wallet.canPay(any(), any())).thenReturn(true);
        when(engine.bankAvailable(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.payQuoted(TARGET, TARGET_PAYER, "TTOK", 200, PaymentMode.BANQUE_MISR,
                BigDecimal.ZERO, null, null, start)).isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> service.payQuoted(TARGET, PAYER, "QTOK", 200, PaymentMode.WALLET,
                BigDecimal.ZERO, null, null, start)).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(410));
        verify(start, never()).start(any(), any(), any(), any(), any(), any(), any());
        verify(engine, never()).payWithWallet(any(), any(), any());
    }

    @Test
    void aTransferredHoldTheSupplierRefusesIsNotCharged() {
        PayAfterHoldService.Start start = transferStart();
        when(engine.payWithWallet(any(), any(), any())).thenReturn(new BookingPaymentEngine.WalletPayment(
                TicketOutcome.failed("E", "Hold expired"), false));
        assertThatThrownBy(() -> service.payQuoted(TARGET, TARGET_PAYER, "TTOK", 200, PaymentMode.WALLET,
                BigDecimal.ZERO, null, null, start)).isInstanceOfSatisfying(BookingFailedException.class,
                e -> assertThat(e.getMessage()).isEqualTo("Hold expired"));
        // The engine debits a wallet only for a booked ticket; the target's payment ends there.
        verify(engine).payWithWallet(eq(TARGET_PAYER), any(), any());
    }
}
