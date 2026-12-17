package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingpayment.repository.PaidBookingRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.TripHashRepository;
import com.odeysys.common.reissue.repository.ReissueBookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What a confirmed exchange writes; a step that fails is noted for staff and never hides the exchange. */
class ReissueCompletionTest {

    private final ReissueBookRepository repository = mock(ReissueBookRepository.class);
    private final TripHashRepository tripHashes = mock(TripHashRepository.class);
    private final HoldBookingRepository bookings = mock(HoldBookingRepository.class);
    private final PaidBookingRepository paid = mock(PaidBookingRepository.class);
    private final ReissueCompletion completion = new ReissueCompletion(repository, tripHashes, bookings, paid);

    @BeforeEach
    void allWorks() {
        when(repository.markReissued(REF, 55)).thenReturn(1);
        when(repository.updateRecordData(REF, "NEW-1", "{\"offers\":{}}", true)).thenReturn(1);
    }

    @Test
    void historyRetirementRecordAndHashesInThatOrder() {
        completion.complete(ReissueTicketingTest.order());

        InOrder order = inOrder(repository, tripHashes);
        order.verify(repository).insertHistory(REF, "NEW-1");
        order.verify(repository).markReissued(REF, 55);
        order.verify(repository).updateRecordData(REF, "NEW-1", "{\"offers\":{}}", true);
        order.verify(tripHashes).release(REF);
        order.verify(tripHashes).insert("NEW-1", 1, "h1");
        order.verify(tripHashes).insert("NEW-1", 3, "h3");
        verify(bookings, never()).insertLogNote(anyLong(), anyInt(), anyInt(), anyString(), anyString(), any());
    }

    @Test
    void everyFailedStepIsNotedAndTheOthersStillRun() {
        doThrow(new IllegalStateException("db")).when(repository).insertHistory(any(), any());
        when(repository.markReissued(REF, 55)).thenReturn(0);
        when(repository.updateRecordData(any(), any(), any(), eq(true))).thenThrow(new IllegalStateException("db"));
        doThrow(new IllegalStateException("taken")).when(tripHashes).insert(any(), anyInt(), any());
        doThrow(new IllegalStateException("db")).when(paid).placeInQueue(anyLong());

        assertThatCode(() -> completion.complete(ReissueTicketingTest.order())).doesNotThrowAnyException();

        verify(repository).markReissued(REF, 55);
        verify(bookings, times(4)).insertLogNote(eq(900L), anyInt(), eq(27),
                argThat(text -> text.startsWith("Reissue of BK1 was exchanged at the airline")), anyString(), any());
    }
}
