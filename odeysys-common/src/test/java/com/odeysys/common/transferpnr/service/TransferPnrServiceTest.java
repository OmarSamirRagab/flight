package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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
    private TransferPnrService service;

    @BeforeEach
    void setUp() {
        repository = mock(TransferPnrRepository.class);
        writer = mock(TransferPnrRequestWriter.class);
        payAfterHold = mock(PayAfterHoldService.class);
        service = new TransferPnrService(repository, writer, payAfterHold);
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
}
