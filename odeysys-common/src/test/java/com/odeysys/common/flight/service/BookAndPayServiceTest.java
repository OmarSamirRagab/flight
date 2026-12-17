package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.BookingTarget;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.PaidBookingStarter;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.BookConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PassengerDetails;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static com.odeysys.common.flight.service.HoldBookingRowsBuilderTest.AGENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BookAndPayServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Payer PAYER = new Payer(7, 3, "AGN1", "EGP", 1, 1, 2, "ODY", "sess", "node1");
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1, 1,
            Map.of());
    private static final TicketOutcome BOOKED = TicketOutcome.booked("PNR", "GDS", null, List.of());

    private PassengerDetails details;
    private FlightTokenStore tokenStore;
    private SupplierAccountRepository accounts;
    private BookConnector connector;
    private PaidBookingStarter starter;
    private WalletService wallet;
    private BookingPaymentEngine engine;
    private NewBookingTicketing ticketing;
    private BookAndPayService service;
    private ConfirmedFlight flight;

    @BeforeEach
    void setUp() {
        PassengerStepRepository stepRepository = mock(PassengerStepRepository.class);
        when(stepRepository.airportCountries(any())).thenReturn(Map.of("CAI", new AirportCountry(1, "EG"),
                "JED", new AirportCountry(2, "SA")));
        PassengerDetailsService passengerDetails = mock(PassengerDetailsService.class);
        details = mock(PassengerDetails.class);
        when(details.directBookAllowed()).thenReturn(true);
        when(passengerDetails.details(any(), any())).thenReturn(details);
        BookingTravellerRepository travellers = mock(BookingTravellerRepository.class);
        when(travellers.findCountryId("EG")).thenReturn(Optional.of(67));
        ExchangeRateService exchangeRates = mock(ExchangeRateService.class);
        when(exchangeRates.rate(anyString(), anyString(), any())).thenReturn(Optional.of(BigDecimal.ONE));
        tokenStore = mock(FlightTokenStore.class);
        when(tokenStore.delete("TOK", "AGN1", 7)).thenReturn(true);
        accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(ACCOUNT));
        connector = mock(BookConnector.class);
        when(connector.supports(ACCOUNT)).thenReturn(true);
        ticketing = new NewBookingTicketing(accounts, List.of(connector), JSON);
        starter = mock(PaidBookingStarter.class);
        when(starter.create(any(), any(), any(), any(), anyInt(), any(), any(), any())).thenAnswer(call ->
                new StartedPayment(300, "ODY-TR1", call.getArgument(6), call.getArgument(7), new BookingTarget(100,
                        200, "ORD", "REF", BigDecimal.TEN, LocalDate.of(2027, 1, 10), 7, 0, 42)));
        wallet = mock(WalletService.class);
        when(wallet.canPay(any(), any())).thenReturn(true);
        engine = mock(BookingPaymentEngine.class);
        when(engine.bankAvailable(any(), any())).thenReturn(true);
        service = new BookAndPayService(stepRepository, passengerDetails, travellers, exchangeRates,
                mock(SystemSettingService.class), tokenStore, ticketing, starter, wallet, engine);
        flight = PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE);
    }

    private BookAndPayService.Request request(PaymentMode mode, ConfirmedFlight flight) {
        return request(mode, flight, SelectedExtras.NONE);
    }

    private BookAndPayService.Request request(PaymentMode mode, ConfirmedFlight flight, SelectedExtras extras) {
        return new BookAndPayService.Request("TOK", flight, List.of(HoldBookingRowsBuilderTest.adult()), true, AGENT,
                new PassengerDetailsService.Agent("AGN1", "BR1", "11", "12", 1, "agent@x.com", "100", true), PAYER,
                mode, new BigDecimal(mode.isBank() ? "2" : "0"), "https://f/return", null, extras);
    }

    private void walletOutcome(TicketOutcome outcome) {
        when(engine.payWithWallet(any(), any(), any())).thenReturn(
                new BookingPaymentEngine.WalletPayment(outcome, outcome.booked()));
    }

    private PaymentAmounts savedAmounts() {
        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        verify(starter).create(any(), any(), any(), any(), eq(42), any(), any(), amounts.capture());
        return amounts.getValue();
    }

    private void verifyNothingSaved() {
        verify(starter, never()).create(any(), any(), any(), any(), anyInt(), any(), any(), any());
        verify(tokenStore, never()).delete(any(), any(), anyInt());
    }

    private static ConfirmedFlight gds(ConfirmedFlight f) {
        FlightOffer o = f.offer();
        return f.withOffer(new FlightOffer(o.supplierName(), o.supplierType(), o.credentialId(), o.refundableInfo(),
                o.journeys(), o.paxFares(), o.price(), null, null, false, false, o.state(), o.pricing()));
    }

    @Test
    void theWalletPaysTheServerPriceLessDiscountAfterTheTokenIsUsedUp() {
        walletOutcome(BOOKED);
        BookAndPayService.Placed placed = service.bookAndPay(request(PaymentMode.WALLET, flight));

        assertThat(placed).isEqualTo(new BookAndPayService.Placed("ORD", "REF", "ODY-TR1", null));
        // selling 132 - discount 4; agency and agent markup are the agency's own money
        assertThat(savedAmounts().payAmount()).isEqualByComparingTo("128");
        InOrder order = inOrder(wallet, starter, tokenStore, engine);
        order.verify(wallet).canPay(PAYER, new BigDecimal("128.00"));
        order.verify(starter).create(any(), any(), any(), any(), anyInt(), any(), any(), any());
        order.verify(tokenStore).delete("TOK", "AGN1", 7);
        order.verify(engine).payWithWallet(eq(PAYER), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theTicketingAsksTheSupplierForTheConfirmedOffer() {
        walletOutcome(BOOKED);
        when(connector.book(any(), any())).thenReturn(BOOKED);
        service.bookAndPay(request(PaymentMode.WALLET, flight.withCurrentIdentity("OFF-P", "resp-P")));

        ArgumentCaptor<Supplier<TicketOutcome>> call = ArgumentCaptor.forClass(Supplier.class);
        verify(engine).payWithWallet(any(), any(), call.capture());
        verify(connector, never()).book(any(), any());
        assertThat(call.getValue().get()).isEqualTo(BOOKED);
        verify(connector).book(eq(ACCOUNT), org.mockito.ArgumentMatchers.argThat(c ->
                "OFF-P".equals(c.selectedOfferId()) && "resp-P".equals(c.fareConfirmResponseId())
                        && c.sendEmailNotification() && "agent@x.com".equals(c.contactEmail())));
    }

    @Test
    void aFailedBookingAnswersTheOrderExceptForAGds() {
        walletOutcome(TicketOutcome.failed("NDC-1", "Fare expired"));
        assertThat(service.bookAndPay(request(PaymentMode.WALLET, flight)).orderId()).isEqualTo("ORD");

        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, gds(flight))))
                .isInstanceOfSatisfying(BookingFailedException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("Fare expired");
                    assertThat(e.getData()).isEqualTo(new BookingFailedException.Data("ORD", "REF"));
                });
    }

    @Test
    void anUnknownOutcomeNeverLooksLikeASuccess() {
        walletOutcome(TicketOutcome.unknown("TIMEOUT", "Read timed out"));
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOf(BookingFailedException.class).hasMessage(BookingPaymentEngine.MSG_UNDER_PROCESS);
    }

    @Test
    void aBankPaymentOpensThePageAndCallsNoSupplierYet() {
        BankGateway.Session session = new BankGateway.Session("M1", "S1", "proof", "136.00", null);
        when(engine.openBankPayment(any(), any(), any())).thenReturn(session);
        BookAndPayService.Placed placed = service.bookAndPay(request(PaymentMode.BANQUE_MISR, flight));

        assertThat(placed.session()).isSameAs(session);
        // card 128 + agent markup 5 + 2% of 128
        assertThat(savedAmounts().gatewayAmount()).isEqualByComparingTo("135.56");
        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), eq("https://f/return"), any());
        assertThat(pending.getValue().agentMarkup()).isEqualByComparingTo("5");
        assertThat(pending.getValue().tripHashes()).hasSize(1);
        verify(connector, never()).book(any(), any());
        verify(wallet, never()).canPay(any(), any());
    }

    @Test
    void aWaitingPaymentSurvivesTheStoreAndIssuesTheSameOrder() {
        when(engine.openBankPayment(any(), any(), any())).thenReturn(
                new BankGateway.Session("M1", "S1", "proof", "136.00", null));
        service.bookAndPay(request(PaymentMode.CREDIT_AGRICOLE, flight));
        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), any(), any());

        PendingBankPayment read = JSON.readValue(JSON.writeValueAsString(pending.getValue()),
                PendingBankPayment.class);
        assertThat(read).isEqualTo(pending.getValue());
        assertThat(read.agentMarkup()).isZero();
        assertThat(read.toString()).doesNotContain("a1234567");

        when(connector.book(any(), any())).thenReturn(BOOKED);
        assertThat(ticketing.issue(read)).isEqualTo(BOOKED);
        verify(connector).book(eq(ACCOUNT), org.mockito.ArgumentMatchers.argThat(c ->
                c.passengers().equals(List.of(HoldBookingRowsBuilderTest.adult()))
                        && c.offer().equals(flight.offer().state())));
    }

    @Test
    void anAccountRemovedWhileTheCustomerPaidIsAFailureNotACall() {
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of());
        assertThat(ticketing.issue(new NewBookingTicketing.Order(11, 12, 42, null)).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void aRepeatedRequestWithTheSameTokenIsAbandonedUncharged() {
        when(tokenStore.delete("TOK", "AGN1", 7)).thenReturn(false);
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOf(BookingFailedException.class);
        verify(engine).abandon(eq(PAYER), any(), any());
        verify(engine, never()).payWithWallet(any(), any(), any());

        when(tokenStore.delete("TOK", "AGN1", 7)).thenThrow(new IllegalStateException("redis"));
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.BANQUE_MISR, flight)))
                .isInstanceOf(BookingFailedException.class);
        verify(engine, never()).openBankPayment(any(), any(), any());
    }

    @Test
    void passengersAlreadyBookedAnswer409AndKeepTheToken() {
        when(starter.create(any(), any(), any(), any(), anyInt(), any(), any(), any()))
                .thenThrow(new LegacyErrorModelException(400, HoldBookingWriter.MSG_DUPLICATE_BOOKING));
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOfSatisfying(BookingFailedException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo(HoldBookingWriter.MSG_DUPLICATE_BOOKING);
                    assertThat(e.getData()).isNull();
                });
        verify(tokenStore, never()).delete(any(), any(), anyInt());
    }

    @Test
    void aWalletThatCannotPayIsRefusedBeforeAnythingIsSaved() {
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOf(BookingFailedException.class).hasMessage(BookingPaymentEngine.MSG_WALLET);
        verifyNothingSaved();
    }

    @Test
    void aBankWithoutAnAccountIsRefusedBeforeAnythingIsSaved() {
        when(engine.bankAvailable(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.BANQUE_MISR, flight)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        verifyNothingSaved();
    }

    @Test
    void anotherCurrencyThanTheAgencysIsRefused() {
        FlightOffer o = flight.offer();
        FlightOffer.Price p = o.price();
        ConfirmedFlight usd = flight.withOffer(new FlightOffer(o.supplierName(), o.supplierType(), o.credentialId(),
                o.refundableInfo(), o.journeys(), o.paxFares(), new FlightOffer.Price(p.base(), p.taxes(), p.total(),
                "USD", p.supplierTotal(), p.supplierCurrency(), p.rate()), null, null, false, true, o.state(),
                o.pricing()));
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, usd)))
                .isInstanceOf(BookingFailedException.class).hasMessage(BookAndPayService.MSG_AMOUNT);
        verifyNothingSaved();
    }

    @Test
    void aFlightThatMayNotBeBookedOrWhoseAccountIsGoneIsRefused() {
        when(details.directBookAllowed()).thenReturn(false);
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        when(details.directBookAllowed()).thenReturn(true);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of());
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(410));
        verifyNothingSaved();
    }

    @Test
    void invalidPassengersAreRefusedFirst() {
        PassengerInput noName = new PassengerInput(1, 1, 0, null, "", "", LocalDate.of(1990, 1, 1), "o@x.com", "20",
                "100", new PassengerInput.Document(1, "a1234567", LocalDateTime.now().toLocalDate().plusYears(3)),
                "EG");
        BookAndPayService.Request r = request(PaymentMode.WALLET, flight);
        assertThatThrownBy(() -> service.bookAndPay(new BookAndPayService.Request(r.token(), r.flight(),
                List.of(noName), true, r.agent(), r.ruleAgent(), r.payer(), r.mode(), r.surchargePercent(), null,
                null, SelectedExtras.NONE))).isInstanceOf(LegacyErrorModelException.class);
        verifyNothingSaved();
    }

    /** A bag of 20.50 (supplier 2) and a seat of 10. */
    private static SelectedExtras extras() {
        return new SelectedExtras(List.of(ExtraRowsBuilderTest.passenger("T1", PaxType.ADT, true, List.of(),
                List.of(ExtraRowsBuilderTest.bag("B20", "20.50", 2, true, "S1", "CAI", "JED")),
                List.of(ExtraRowsBuilderTest.seat("1A", 10, "S1", "CAI", "JED")))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theExtrasAreChargedSavedAndSentAlike() {
        walletOutcome(BOOKED);
        when(connector.supportsExtras(any(), any())).thenReturn(true);
        when(connector.book(any(), any())).thenReturn(BOOKED);
        SelectedExtras extras = extras();
        service.bookAndPay(request(PaymentMode.WALLET, flight, extras));

        assertThat(savedAmounts().payAmount()).isEqualByComparingTo("158.50");
        ArgumentCaptor<HoldBookingRows> rows = ArgumentCaptor.forClass(HoldBookingRows.class);
        verify(starter).create(rows.capture(), any(), any(), any(), anyInt(), any(), any(), any());
        assertThat(rows.getValue().extrasTotal()).isEqualByComparingTo("30.50");
        assertThat(rows.getValue().extras()).hasSize(2);
        ArgumentCaptor<Supplier<TicketOutcome>> call = ArgumentCaptor.forClass(Supplier.class);
        verify(engine).payWithWallet(any(), any(), call.capture());
        call.getValue().get();
        verify(connector).book(eq(ACCOUNT), org.mockito.ArgumentMatchers.argThat(c -> extras.equals(c.extras())));
    }

    @Test
    void theBankChargesTheExtrasAndTheWaitingBookingKeepsThem() {
        when(engine.openBankPayment(any(), any(), any())).thenReturn(
                new BankGateway.Session("M1", "S1", "proof", "136.00", null));
        when(connector.supportsExtras(any(), any())).thenReturn(true);
        when(connector.book(any(), any())).thenReturn(BOOKED);
        service.bookAndPay(request(PaymentMode.BANQUE_MISR, flight, extras()));

        // card 158.50 + agent markup 5 + 2% of 158.50
        assertThat(savedAmounts().gatewayAmount()).isEqualByComparingTo("166.67");
        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), any(), any());
        ticketing.issue(pending.getValue());
        verify(connector).book(eq(ACCOUNT), org.mockito.ArgumentMatchers.argThat(c -> extras().equals(c.extras())));
    }

    @Test
    void extrasTheSupplierCallCannotCarryRefuseTheBooking() {
        when(connector.supportsExtras(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.bookAndPay(request(PaymentMode.WALLET, flight, extras())))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
        verifyNothingSaved();
    }
}
