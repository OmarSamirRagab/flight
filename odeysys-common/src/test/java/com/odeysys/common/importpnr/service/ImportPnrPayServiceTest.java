package com.odeysys.common.importpnr.service;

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
import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.importpnr.ImportPnrTestData;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrSessionStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportPnrPayServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BookingAgent AGENT = new BookingAgent(7, "AGN1", "Best Travel", "BR1", "Main", "11", "12",
            "67", "agent@x.com", 11, 12, "corr", "ODY", "node1");
    private static final Payer PAYER = new Payer(7, 3, "AGN1", "EGP", 1, 1, 2, "ODY", "sess", "node1");
    private static final SupplierAccount ACCOUNT =
            new SupplierAccount(1, "Galileo", 1, 42, "GAL", "USD", 0, 1, 1, Map.of());
    private static final TicketOutcome BOOKED =
            TicketOutcome.booked(null, null, null, List.of(new TicketOutcome.Ticket(1, "0771", "MS")));

    private final ImportPnrService imports = mock(ImportPnrService.class);
    private final ImportPnrChecks checks = mock(ImportPnrChecks.class);
    private final ImportPnrSessionStore sessions = mock(ImportPnrSessionStore.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final ImportPnrConnector connector = mock(ImportPnrConnector.class);
    private final ImportPnrTicketing ticketing = new ImportPnrTicketing(accounts, List.of(connector), JSON);
    private final PassengerStepRepository organizations = mock(PassengerStepRepository.class);
    private final BookingTravellerRepository countries = mock(BookingTravellerRepository.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final PaidBookingStarter starter = mock(PaidBookingStarter.class);
    private final WalletService wallet = mock(WalletService.class);
    private final BookingPaymentEngine engine = mock(BookingPaymentEngine.class);
    private final ImportPnrPayService service = new ImportPnrPayService(imports, checks, sessions, ticketing,
            organizations, countries, rates, starter, wallet, engine);

    private static ImportPnrSession session(boolean ticketed, boolean rechecked) {
        ImportedPnr.Passenger baby = new ImportedPnr.Passenger(PaxType.INF, "", "BABY", "DOE", true, null, 1, false,
                1, "b@x.com", null, "B1", null, "EG");
        ImportedPnr pnr = ImportPnrTestData.pnr(ticketed, ImportPnrTestData.john(), baby);
        FlightOffer offer = ImportPnrTestData.offer("10000").withPricing(new FlightOffer.Pricing(Map.of(),
                new BigDecimal("100"), new BigDecimal("40"), BigDecimal.ZERO, new BigDecimal("10100"),
                new BigDecimal("25"), null));
        return new ImportPnrSession(pnr, new ConfirmedFlight(7, "AGN1", ImportPnrService.query(pnr).tripType(), false,
                "cycle", BigDecimal.ZERO, ImportPnrService.query(pnr), offer, null, null, ConfirmedOfferFlags.NONE,
                false, Instant.EPOCH), "{\"priced\":1}", rechecked);
    }

    @BeforeEach
    void setUp() {
        stored(session(false, true));
        when(connector.supports("Galileo")).thenReturn(true);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of(ACCOUNT));
        when(organizations.findOrganizationPhone("AGN1")).thenReturn(Optional.of("0100"));
        when(countries.findCountryId("EG")).thenReturn(Optional.of(67));
        when(rates.rate(anyString(), anyString(), any())).thenReturn(Optional.of(BigDecimal.ONE));
        when(starter.create(any(), any(), any(), any(), anyInt(), any(), any(), any())).thenAnswer(call ->
                new StartedPayment(300, "ODY-TR1", call.getArgument(6), call.getArgument(7), new BookingTarget(100,
                        200, "ORD", "REF", BigDecimal.TEN, LocalDate.of(2027, 1, 10), 7, 0, 42)));
        when(sessions.delete("TOK")).thenReturn(true);
        when(wallet.canPay(any(), any())).thenReturn(true);
        when(engine.bankAvailable(any(), any())).thenReturn(true);
        outcome(BOOKED);
    }

    private void stored(ImportPnrSession session) {
        when(imports.load("AGN1", 7, "TOK")).thenReturn(session);
    }

    private void outcome(TicketOutcome outcome) {
        when(engine.payWithWallet(any(), any(), any()))
                .thenReturn(new BookingPaymentEngine.WalletPayment(outcome, outcome.booked()));
    }

    private ImportPnrPayService.Placed pay(PaymentMode mode) {
        return service.pay(new ImportPnrPayService.Request("TOK", AGENT, PAYER, mode,
                new BigDecimal(mode.isBank() ? "2" : "0"), false, "https://f/return", null));
    }

    private HoldBookingRows rows() {
        ArgumentCaptor<HoldBookingRows> rows = ArgumentCaptor.forClass(HoldBookingRows.class);
        verify(starter).create(rows.capture(), any(), any(), any(), eq(42), any(), any(), any());
        return rows.getValue();
    }

    @Test
    void savesUsesTheTokenUpThenPaysOnce() {
        assertThat(pay(PaymentMode.WALLET)).isEqualTo(
                new ImportPnrPayService.Placed("ORD", "REF", "ODY-TR1", null));

        ArgumentCaptor<PaymentAmounts> amounts = ArgumentCaptor.forClass(PaymentAmounts.class);
        InOrder order = inOrder(checks, wallet, starter, sessions, engine);
        order.verify(checks).checkNotBooked("ABC123", "AGN1", "BR1");
        order.verify(wallet).canPay(any(), any());
        order.verify(starter).create(any(), any(), eq(LocalDate.of(2027, 1, 10)), any(), eq(42), eq(PAYER),
                eq(PaymentMode.WALLET), amounts.capture());
        order.verify(sessions).delete("TOK");
        order.verify(engine, times(1)).payWithWallet(eq(PAYER), any(), any());
        // Selling price less discount; the agency markup is the agency's own money.
        assertThat(amounts.getValue().payAmount()).isEqualByComparingTo("10060");
    }

    @Test
    void theRowsSayItIsAnImport() {
        pay(PaymentMode.WALLET);
        HoldBookingRows rows = rows();
        assertThat(rows.book()).containsEntry("IMPORT_PNR_CASE", 1).containsEntry("MANUAL_IMPORT_PRICING", 0)
                .containsEntry("TRIP_TYPE", 3).containsEntry("SUPPLIER_NAME", "Galileo");
        assertThat(rows.segments()).hasSize(2).allSatisfy(s -> assertThat(s).containsEntry("SP_PNR", "ABC123")
                .containsEntry("AIRLINE_PNR", "MSLOC").containsEntry("UNIVERSAL_RECORD_LOCATOR", "UR1")
                .containsEntry("RESERVATION_RECORD_LOCATOR", "AR1").containsEntry("VENDOR_TYPE", 1));
        assertThat(rows.passengers().getFirst()).containsEntry("LEAD_PASSENGER", 1).containsEntry("GENDER", 0)
                .containsEntry("TITLE", 0).containsEntry("PASSPORT_NO", "A123")
                .containsEntry("EMAIL_ID", "agent@x.com");
        assertThat(rows.passengers().get(1)).containsEntry("PASSENGER_TYPE", 2).containsEntry("LEAD_PASSENGER", 0)
                .containsEntry("GENDER", 1).containsEntry("AGE", 1).containsEntry("EMAIL_ID", "b@x.com");
        assertThat(rows.invoice()).containsEntry("TICKETING_PCC_ID", 42).containsEntry("SEARCH_PCC_ID", 42);
        assertThat(rows.tripHashes()).hasSize(2).doesNotHaveDuplicates();
    }

    @Test
    @SuppressWarnings("unchecked")
    void theTicketIsAskedOnlyByTheEngineWithThePaidPrice() {
        when(connector.issue(any(), any())).thenReturn(BOOKED);
        pay(PaymentMode.WALLET);
        ArgumentCaptor<Supplier<TicketOutcome>> call = ArgumentCaptor.forClass(Supplier.class);
        verify(engine).payWithWallet(any(), any(), call.capture());
        verify(connector, never()).issue(any(), any());

        assertThat(call.getValue().get()).isEqualTo(BOOKED);
        verify(connector, times(1)).issue(ACCOUNT, new TicketOrder(session(false, true).pnr(), "{\"priced\":1}",
                new Remarks("REF", "AGN1", "Best Travel", "0100")));
    }

    @Test
    void aBankPaymentTicketsTheSameOrderAfterTheConfirmation() {
        BankGateway.Session page = new BankGateway.Session("M1", "S1", "proof", "10261.20", null);
        when(engine.openBankPayment(any(), any(), any())).thenReturn(page);
        when(connector.issue(any(), any())).thenReturn(BOOKED);

        assertThat(pay(PaymentMode.BANQUE_MISR).session()).isSameAs(page);

        ArgumentCaptor<PendingBankPayment> pending = ArgumentCaptor.forClass(PendingBankPayment.class);
        verify(engine).openBankPayment(pending.capture(), eq("https://f/return"), any());
        verify(connector, never()).issue(any(), any());
        verify(engine, never()).payWithWallet(any(), any(), any());
        PendingBankPayment read = JSON.readValue(JSON.writeValueAsString(pending.getValue()), PendingBankPayment.class);
        assertThat(read.flow()).isEqualTo(ticketing.flow());
        assertThat(read.tripHashes()).hasSize(2);
        assertThat(read.toString()).doesNotContain("A123");
        assertThat(ticketing.issue(read)).isEqualTo(BOOKED);
        verify(connector).issue(eq(ACCOUNT), any());
    }

    @Test
    void anUnknownOrFailedTicketIsNeverShownAsSuccess() {
        outcome(TicketOutcome.unknown("AirTicketing", "timeout"));
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).isInstanceOf(BookingFailedException.class)
                .hasMessage(BookingPaymentEngine.MSG_UNDER_PROCESS);
        outcome(TicketOutcome.failed("ERR", "Pricing Change"));
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).isInstanceOfSatisfying(BookingFailedException.class, e -> {
            assertThat(e.getMessage()).isEqualTo("Pricing Change");
            assertThat(e.getData()).isEqualTo(new BookingFailedException.Data("ORD", "REF"));
        });
    }

    @Test
    void aTokenUsedByAnotherRequestPaysNothing() {
        when(sessions.delete("TOK")).thenReturn(false);
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).isInstanceOf(BookingFailedException.class);
        verify(engine).abandon(eq(PAYER), any(), anyString());
        verify(engine, never()).payWithWallet(any(), any(), any());
    }

    @Test
    void refusedBeforeAnythingIsSaved() {
        stored(session(true, true));
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).hasMessage(ImportPnrPayService.MSG_TICKETED);
        stored(session(false, false));
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).hasMessage(ImportPnrPayService.MSG_NOT_PRICED);
        stored(session(false, true));
        doThrow(LegacyApiException.conflict("exists")).when(checks).checkNotBooked(any(), any(), any());
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).hasMessage("exists");
        org.mockito.Mockito.reset(checks);
        when(wallet.canPay(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).hasMessage(BookingPaymentEngine.MSG_WALLET);
        when(engine.bankAvailable(any(), any())).thenReturn(false);
        assertThatThrownBy(() -> pay(PaymentMode.BANQUE_MISR)).isInstanceOf(LegacyApiException.class);
        when(accounts.findSearchAccounts(11, 12)).thenReturn(List.of());
        assertThatThrownBy(() -> pay(PaymentMode.WALLET)).isInstanceOf(LegacyErrorModelException.class);
        verifyNoInteractions(starter);
        verify(sessions, never()).delete(any());
    }
}
