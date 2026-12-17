package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
    private TransferPnrService service;

    @BeforeEach
    void setUp() {
        repository = mock(TransferPnrRepository.class);
        service = new TransferPnrService(repository);
        when(repository.pnrExists("ABC123")).thenReturn(true);
        when(repository.findBooking("ABC123")).thenReturn(Optional.of(
                new TransferPnrRepository.PnrBooking("REF1", "BR1", "AGN1", 3)));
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
}
