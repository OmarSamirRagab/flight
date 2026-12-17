package com.odeysys.common.transferpnr.service;

import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferPnrRequestWriterTest {

    private final TransferPnrRepository repository = mock(TransferPnrRepository.class);
    private final TransferPnrRequestWriter writer = new TransferPnrRequestWriter(repository);

    @Test
    void theRequestIsSavedUnderTheBookingLock() {
        writer.send("REF1", "ABC123", "AGN1", "AGN2", 7);
        InOrder order = inOrder(repository);
        order.verify(repository).lockBooking("REF1");
        order.verify(repository).pendingExists("ABC123");
        order.verify(repository).insertPending("REF1", "ABC123", "AGN1", "AGN2", 7);
    }

    @Test
    void aRequestSavedMeanwhileByAnotherCallWins() {
        when(repository.pendingExists("ABC123")).thenReturn(true);
        assertThatThrownBy(() -> writer.send("REF1", "ABC123", "AGN1", "AGN2", 7))
                .isInstanceOf(LegacyMessageException.class).hasMessage(TransferPnrService.MSG_REQUEST_EXISTS);
        verify(repository, never()).insertPending(anyString(), anyString(), anyString(), anyString(), anyInt());
    }
}
