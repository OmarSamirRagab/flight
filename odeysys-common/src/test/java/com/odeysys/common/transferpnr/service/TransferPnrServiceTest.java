package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferPnrServiceTest {

    static final TransferPnrService.Caller OWNER = new TransferPnrService.Caller(7, 3, "AGN1", "BR1", true);
    static final TransferPnrService.Caller TARGET = new TransferPnrService.Caller(8, 3, "AGN2", "BR2", true);
    static final TransferPnrService.Caller OTHER = new TransferPnrService.Caller(9, 3, "AGN3", "BR3", true);
    static final TransferPnrService.Caller NO_OPTION = new TransferPnrService.Caller(7, 3, "AGN1", "BR1", false);

    private TransferPnrRepository repository;
    private TransferPnrRequestWriter writer;
    private PayAfterHoldService payAfterHold;
    private HeldBookingRepository heldBookings;
    private com.odeysys.common.flight.repository.PayAfterHoldQuoteStore quotes;
    private TransferPnrPayStarter payStarter;
    private TransferPnrService service;

    @BeforeEach
    void setUp() {
        repository = mock(TransferPnrRepository.class);
        writer = mock(TransferPnrRequestWriter.class);
        payAfterHold = mock(PayAfterHoldService.class);
        heldBookings = mock(HeldBookingRepository.class);
        quotes = mock(com.odeysys.common.flight.repository.PayAfterHoldQuoteStore.class);
        payStarter = mock(TransferPnrPayStarter.class);
        service = new TransferPnrService(repository, writer, payAfterHold, heldBookings, quotes, payStarter);
        when(repository.pnrExists("ABC123")).thenReturn(true);
        when(repository.findBooking("ABC123")).thenReturn(Optional.of(
                new TransferPnrRepository.PnrBooking("REF1", "BR1", "AGN1", 3, "AJet")));
        when(repository.findPendingTarget("ABC123")).thenReturn(Optional.of("AGN2"));
    }

    @Test
    void theOwnerAndThePendingTargetSeeTheAgency() {
        assertThat(service.pnrAgency(OWNER, "ABC123")).isEqualTo("AGN1");
        assertThat(service.pnrAgency(TARGET, "ABC123")).isEqualTo("AGN1");
    }

    @Test
    void anyOtherAgencyIsToldThePnrIsNotFound() {
        assertThatThrownBy(() -> service.pnrAgency(OTHER, "ABC123"))
                .isInstanceOfSatisfying(LegacyMessageException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(TransferPnrService.MSG_PNR_NOT_FOUND);
                });
        when(repository.findPendingTarget("ABC123")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.pnrAgency(TARGET, "ABC123")).isInstanceOf(LegacyMessageException.class);
        assertThatThrownBy(() -> service.pnrAgency(OWNER, "ZZZ999")).isInstanceOf(LegacyMessageException.class);
    }

    @Test
    void anAgencyWithoutTheTransferOptionIsRefusedBeforeAnyRead() {
        assertThatThrownBy(() -> service.pnrAgency(NO_OPTION, "ABC123"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        assertThatThrownBy(() -> service.checkTargetAgency(NO_OPTION, "AGN2"))
                .isInstanceOf(LegacyErrorModelException.class);
        assertThatThrownBy(() -> service.pnrAgency(null, "ABC123")).isInstanceOf(LegacyErrorModelException.class);
        verify(repository, never()).pnrExists(any());
        verify(repository, never()).agencyExists(any());
    }

    @Test
    void theTargetAgencyMustExist() {
        when(repository.agencyExists("AGN2")).thenReturn(true);
        service.checkTargetAgency(OWNER, "AGN2");
        assertThatThrownBy(() -> service.checkTargetAgency(OWNER, "AGN404"))
                .isInstanceOfSatisfying(LegacyMessageException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("Target Agency not found: AGN404"));
    }

    private void sendable() {
        when(repository.findPendingTarget("ABC123")).thenReturn(Optional.empty());
        when(repository.agencyExists("AGN2")).thenReturn(true);
        when(repository.setting(TransferPnrService.SETTING_LIMIT)).thenReturn(Optional.of("5"));
        when(repository.setting(TransferPnrService.SETTING_OTHER_COUNTRY)).thenReturn(Optional.of("0"));
        when(repository.countryOf("AGN1")).thenReturn(Optional.of(64));
        when(repository.countryOf("AGN2")).thenReturn(Optional.of(64));
        when(repository.transferOptionOn("AGN2")).thenReturn(true);
        when(payAfterHold.supports("AJet")).thenReturn(true);
    }

    private void refused(TransferPnrService.Caller caller, String from, String to, String message) {
        assertThatThrownBy(() -> service.send(caller, "ABC123", from, to))
                .isInstanceOfSatisfying(LegacyMessageException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(message);
                });
    }

    @Test
    void theOwnerSendsAPendingRequestInItsOwnName() {
        sendable();
        assertThat(service.send(OWNER, "ABC123", "AGN1", "AGN2"))
                .isEqualTo("Transfer PNR successfully processed to agency: AGN2");
        verify(writer).send("REF1", "ABC123", "AGN1", "AGN2", 7);
    }

    @Test
    void onlyAnAgencyUserOfTheOwningAgencySendsInItsOwnName() {
        sendable();
        refused(TARGET, "AGN1", "AGN3", TransferPnrService.MSG_NOT_YOURS);
        refused(OWNER, "AGN9", "AGN2", TransferPnrService.MSG_NOT_YOURS);
        refused(new TransferPnrService.Caller(7, 2, "AGN1", "BR1", true), "AGN1", "AGN2",
                TransferPnrService.MSG_NOT_YOURS);
        verify(writer, never()).send(anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void theLegacyRulesAreChecked() {
        sendable();
        when(repository.findBooking("ABC123")).thenReturn(Optional.of(
                new TransferPnrRepository.PnrBooking("REF1", "BR1", "AGN1", 2, "AJet")));
        refused(OWNER, "AGN1", "AGN2", TransferPnrService.MSG_NOT_ON_HOLD);
        when(repository.findBooking("ABC123")).thenReturn(Optional.of(
                new TransferPnrRepository.PnrBooking("REF1", "BR1", "AGN1", 3, "AJet")));
        refused(OWNER, "AGN1", "AGN404", "Target Agency not found: AGN404");
        when(repository.agencyExists("AGN1")).thenReturn(true);
        refused(OWNER, "AGN1", "AGN1", TransferPnrService.MSG_SAME_AGENCY);
        when(repository.pendingExists("ABC123")).thenReturn(true);
        refused(OWNER, "AGN1", "AGN2", TransferPnrService.MSG_REQUEST_EXISTS);
        when(repository.pendingExists("ABC123")).thenReturn(false);
        when(repository.countRejected("ABC123", "AGN1", "AGN2")).thenReturn(5L);
        refused(OWNER, "AGN1", "AGN2", "PNR exceed the maximum limit for transfer to agency: AGN2");
        when(repository.countRejected("ABC123", "AGN1", "AGN2")).thenReturn(4L);
        when(repository.countryOf("AGN2")).thenReturn(Optional.of(10));
        refused(OWNER, "AGN1", "AGN2", TransferPnrService.MSG_OTHER_COUNTRY);
        when(repository.setting(TransferPnrService.SETTING_OTHER_COUNTRY)).thenReturn(Optional.of("1"));
        when(repository.transferOptionOn("AGN2")).thenReturn(false);
        refused(OWNER, "AGN1", "AGN2", TransferPnrService.MSG_TARGET_NO_OPTION);
        verify(writer, never()).send(anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void aBookingTheNewApplicationCannotPayIsRefusedBeforeSaving() {
        sendable();
        when(payAfterHold.supports("AJet")).thenReturn(false);
        refused(OWNER, "AGN1", "AGN2", "Transfer PNR is not available for AJet bookings yet.");
        verify(writer, never()).send(anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void aFailedSaveIsTheLegacyMessage() {
        sendable();
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("down")).when(writer)
                .send(anyString(), anyString(), anyString(), anyString(), anyInt());
        refused(OWNER, "AGN1", "AGN2", "Transfer PNR failed to proceed to agency : AGN2");
    }

    static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(11, 12, "AGN2", 8, "EGP",
            null, "64", 1, 2);

    private HeldBookingRepository.Book viewable(String currency) {
        when(repository.findPending("ABC123")).thenReturn(Optional.of(new TransferPnrRepository.TransferRequest(5,
                "REF1", "ABC123", "AGN1", "AGN2", 0, LocalDateTime.of(2026, 12, 1, 10, 0))));
        when(repository.findBookId("REF1")).thenReturn(Optional.of(200L));
        HeldBookingRepository.Book book = mock(HeldBookingRepository.Book.class);
        when(book.supplierName()).thenReturn("AJet");
        when(book.currency()).thenReturn(currency);
        when(heldBookings.findBook(200L)).thenReturn(Optional.of(book));
        when(payAfterHold.supports("AJet")).thenReturn(true);
        return book;
    }

    @Test
    void bothAgenciesSeeThePendingRequestPricedWithoutAgentMarkup() {
        HeldBookingRepository.Book book = viewable("EGP");
        PayAfterHoldService.Quote quote = mock(PayAfterHoldService.Quote.class);
        when(payAfterHold.quoteBook(eq(SEARCHER), same(book), eq(BigDecimal.ZERO), any())).thenReturn(quote);
        TransferPnrService.View target = service.view(TARGET, SEARCHER, "ABC123");
        assertThat(target.requestOwner()).isFalse();
        assertThat(target.quote()).isSameAs(quote);
        assertThat(service.view(OWNER, SEARCHER, "ABC123").requestOwner()).isTrue();
    }

    @Test
    void noOtherAgencyOrUserTypeSeesIt() {
        viewable("EGP");
        assertThatThrownBy(() -> service.view(OTHER, SEARCHER, "ABC123"))
                .isInstanceOf(LegacyMessageException.class).hasMessage(TransferPnrService.MSG_PNR_NOT_FOUND);
        assertThatThrownBy(() -> service.view(new TransferPnrService.Caller(8, 2, "AGN2", "BR2", true), SEARCHER,
                "ABC123")).isInstanceOf(LegacyMessageException.class);
        when(repository.findPending("ABC123")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.view(TARGET, SEARCHER, "ABC123"))
                .isInstanceOf(LegacyMessageException.class)
                .hasMessage("No Transfer PNR request found for this PNR: ABC123");
        verify(payAfterHold, never()).quoteBook(any(), any(), any(), any());
    }

    @Test
    void aBookingThatCannotBePricedHereIsACleanConflict() {
        viewable("USD");
        assertThatThrownBy(() -> service.view(TARGET, SEARCHER, "ABC123"))
                .isInstanceOf(LegacyMessageException.class).hasMessage(TransferPnrService.MSG_CURRENCY);
        viewable("EGP");
        when(payAfterHold.supports("AJet")).thenReturn(false);
        assertThatThrownBy(() -> service.view(TARGET, SEARCHER, "ABC123"))
                .isInstanceOf(LegacyMessageException.class)
                .hasMessage("Transfer PNR is not available for AJet bookings yet.");
        verify(payAfterHold, never()).quoteBook(any(), any(), any(), any());
    }

    private void pending() {
        when(repository.findPending("ABC123")).thenReturn(Optional.of(new TransferPnrRepository.TransferRequest(5,
                "REF1", "ABC123", "AGN1", "AGN2", 0, LocalDateTime.of(2026, 12, 1, 10, 0))));
        when(repository.closePending(anyInt(), anyInt(), anyInt())).thenReturn(1);
    }

    @Test
    void theTargetRejectsAndTheSenderCancels() {
        pending();
        assertThat(service.updateStatus(TARGET, "ABC123", TransferPnrRepository.REJECTED))
                .isEqualTo(TransferPnrService.MSG_STATUS_UPDATED);
        verify(repository).closePending(5, TransferPnrRepository.REJECTED, 8);
        service.updateStatus(OWNER, "ABC123", TransferPnrRepository.CANCELLED);
        verify(repository).closePending(5, TransferPnrRepository.CANCELLED, 7);
    }

    @Test
    void noOtherChangeIsAllowed() {
        pending();
        for (Object[] refused : new Object[][]{{OWNER, TransferPnrRepository.REJECTED},
                {TARGET, TransferPnrRepository.CANCELLED}, {TARGET, TransferPnrRepository.ACCEPTED},
                {OWNER, TransferPnrRepository.ACCEPTED}, {TARGET, TransferPnrRepository.PENDING},
                {OTHER, TransferPnrRepository.REJECTED}, {OTHER, TransferPnrRepository.CANCELLED}, {TARGET, null}}) {
            assertThatThrownBy(() -> service.updateStatus((TransferPnrService.Caller) refused[0], "ABC123",
                    (Integer) refused[1])).isInstanceOf(LegacyMessageException.class)
                    .hasMessage(TransferPnrService.MSG_FAILED_UPDATE);
        }
        verify(repository, never()).closePending(anyInt(), anyInt(), anyInt());
    }

    @Test
    void aRequestEndedMeanwhileIsNotChangedAgain() {
        pending();
        when(repository.closePending(anyInt(), anyInt(), anyInt())).thenReturn(0);
        assertThatThrownBy(() -> service.updateStatus(TARGET, "ABC123", TransferPnrRepository.REJECTED))
                .isInstanceOf(LegacyMessageException.class).hasMessage(TransferPnrService.MSG_FAILED_UPDATE);
        when(repository.findPending("ABC123")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateStatus(TARGET, "ABC123", TransferPnrRepository.REJECTED))
                .isInstanceOf(LegacyMessageException.class).hasMessage(TransferPnrService.MSG_PNR_NOT_FOUND);
        assertThatThrownBy(() -> service.updateStatus(NO_OPTION, "ABC123", TransferPnrRepository.CANCELLED))
                .isInstanceOf(LegacyErrorModelException.class);
    }

    // ---------------------------------------------------------------- pay

    private static final com.odeysys.common.bookingpayment.model.Payer TARGET_PAYER =
            new com.odeysys.common.bookingpayment.model.Payer(8, 3, "AGN2", "EGP", 1, 1, 2, "ODY", "s", "n");
    private static final TransferPnrRepository.NewOwner NEW_OWNER =
            new TransferPnrRepository.NewOwner("AGN2", "BR2", 8, "agent@agn2.example", "EGP");

    private TransferPnrRepository.TransferRequest payable() {
        HeldBookingRepository.Book book = viewable("EGP");
        when(book.id()).thenReturn(200L);
        when(book.bookingRef()).thenReturn("REF1");
        when(quotes.find("TTOK", "AGN2", 8)).thenReturn(Optional.of(
                new com.odeysys.common.flight.repository.PayAfterHoldQuoteStore.Quote(8, "AGN2", 200, null,
                        BigDecimal.ZERO)));
        TransferPnrRepository.TransferRequest request = new TransferPnrRepository.TransferRequest(5, "REF1", "ABC123",
                "AGN1", "AGN2", 0, LocalDateTime.of(2026, 12, 1, 10, 0));
        when(repository.findPendingByBookingRef("REF1")).thenReturn(Optional.of(request));
        return request;
    }

    private PayAfterHoldService.Paid pay(TransferPnrService.Caller caller) {
        return service.pay(caller, NEW_OWNER, SEARCHER, TARGET_PAYER, "TTOK",
                com.odeysys.common.bookingpayment.model.PaymentMode.WALLET, BigDecimal.ZERO, null, null);
    }

    @Test
    void theTargetPaysAndItsStartClaimsTheRequestAndTakesTheBookingOver() {
        TransferPnrRepository.TransferRequest request = payable();
        PayAfterHoldService.Paid paid = new PayAfterHoldService.Paid("ORD", "REF1", "ODY-TR2", null);
        org.mockito.ArgumentCaptor<PayAfterHoldService.Start> start =
                org.mockito.ArgumentCaptor.forClass(PayAfterHoldService.Start.class);
        when(payAfterHold.payQuoted(eq(SEARCHER), same(TARGET_PAYER), eq("TTOK"), eq(200L), any(), any(), any(),
                any(), start.capture())).thenReturn(paid);

        assertThat(pay(TARGET)).isSameAs(paid);

        start.getValue().start(TARGET_PAYER, null, null, BigDecimal.ZERO, null, null, BigDecimal.ZERO);
        verify(payStarter).start(same(request), same(NEW_OWNER), same(TARGET_PAYER), any(), any(),
                eq(BigDecimal.ZERO), any(), any(), eq(BigDecimal.ZERO));
    }

    @Test
    void onlyTheTargetAgencyPays() {
        payable();
        var quote = quotes.find("TTOK", "AGN2", 8);
        for (TransferPnrService.Caller caller : new TransferPnrService.Caller[]{
                new TransferPnrService.Caller(7, 3, "AGN1", "BR1", true), OTHER,
                new TransferPnrService.Caller(8, 2, "AGN2", "BR2", true)}) {
            when(quotes.find("TTOK", caller.agencyCode(), 8)).thenReturn(quote);
            assertThatThrownBy(() -> service.pay(caller, NEW_OWNER, new FlightSearchService.Searcher(11, 12,
                    caller.agencyCode(), 8, "EGP", null, "64", 1, 2), TARGET_PAYER, "TTOK",
                    com.odeysys.common.bookingpayment.model.PaymentMode.WALLET, BigDecimal.ZERO, null, null))
                    .isInstanceOf(com.odeysys.common.error.exception.BookingFailedException.class)
                    .hasMessage(TransferPnrService.MSG_NOT_YOURS);
        }
        when(repository.findPendingByBookingRef("REF1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> pay(TARGET)).hasMessage(TransferPnrService.MSG_NOT_YOURS);
        when(quotes.find("TTOK", "AGN2", 8)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> pay(TARGET)).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(410));
        assertThatThrownBy(() -> pay(new TransferPnrService.Caller(8, 3, "AGN2", "BR2", false)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verify(payAfterHold, never()).payQuoted(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(),
                any(), any(), any(), any());
    }

    @Test
    void aBookingInAnotherCurrencyIsRefusedBeforeAnythingIsCharged() {
        payable();
        HeldBookingRepository.Book usd = viewable("USD");
        when(usd.id()).thenReturn(200L);
        when(usd.bookingRef()).thenReturn("REF1");
        assertThatThrownBy(() -> pay(TARGET)).hasMessage(TransferPnrService.MSG_CURRENCY);
        verify(payAfterHold, never()).payQuoted(any(), any(), any(), org.mockito.ArgumentMatchers.anyLong(), any(),
                any(), any(), any(), any());
    }
}
