package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.HoldOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository;
import com.odeysys.common.flight.repository.HoldBookingRepository.Table;
import com.odeysys.common.flight.repository.TripHashRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HoldBookingWriterTest {

    private HoldBookingRepository repository;
    private TripHashRepository tripHashes;
    private BookingTravellerRepository travellers;
    private HoldBookingWriter writer;
    private final Timestamp now = Timestamp.valueOf(LocalDateTime.of(2026, 12, 4, 10, 0));

    @BeforeEach
    void setUp() {
        repository = mock(HoldBookingRepository.class);
        tripHashes = mock(TripHashRepository.class);
        travellers = mock(BookingTravellerRepository.class);
        writer = new HoldBookingWriter(repository, tripHashes, travellers, JsonMapper.builder().build());
        when(repository.insertReturningId(eq(Table.TT_TS_AGENT_ORDER), any())).thenReturn(100L);
        when(repository.insertReturningId(eq(Table.TT_TS_FLIGHT_BOOK), any())).thenReturn(200L);
        when(travellers.findId(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(travellers.nextPaxId()).thenReturn(555);
        when(travellers.findCountryId("EG")).thenReturn(Optional.of(67));
    }

    private HoldBookingRows rows() {
        return HoldBookingRowsBuilderTest.build(HoldBookingRowsBuilderTest.withTaxes(
                PaxTestFlights.oneWay("Svc", ConfirmedOfferFlags.NONE)));
    }

    @Test
    void savesEveryPreSupplierRowOnce() {
        HoldBookingRows rows = rows();
        HoldBookingWriter.SavedHold saved = writer.saveNew(rows, HoldBookingRowsBuilderTest.AGENT,
                LocalDate.of(2027, 1, 10), now);

        assertThat(saved.orderPk()).isEqualTo(100L);
        assertThat(saved.flightBookId()).isEqualTo(200L);
        verify(tripHashes).insert(rows.bookingRef(), 1, rows.tripHashes().getFirst());
        verify(travellers).insert(eq(555), any(), eq("AGN1"), eq("BR1"), eq("7"), eq(now));
        verify(repository, times(1)).insertReturningId(eq(Table.TT_TS_AGENT_ORDER), any());
        verify(repository).insertChild(eq(Table.TT_TS_AGENT_ORDER_PRODUCT_REF), eq(100L), any());
        verify(repository).insertChild(eq(Table.TT_TS_AGENT_ORDER_CUSTOMER), eq(100L), any());
        verify(repository, times(1)).insertReturningId(eq(Table.TT_TS_FLIGHT_BOOK), any());
        verify(repository).insertChild(eq(Table.TT_TS_FB_SEGMENT_DETAIL), eq(200L), any());
        verify(repository).insertChild(eq(Table.TT_TS_FB_PASSENGER_DETAIL), eq(200L), any());
        verify(repository).insertChild(eq(Table.TT_TS_FB_PAX_SEG_BOOK_DETAIL), eq(200L), any());
        verify(repository).insertChild(eq(Table.TT_TS_FB_FLIGHTS_LEG_DETAIL), eq(200L), any());
        verify(repository).insertChild(eq(Table.TT_TS_FB_INVOICE_DETAIL), eq(200L), any());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).insertTaxBreakup(eq(200L), eq(rows.bookingRef()), json.capture());
        assertThat(json.getValue()).startsWith("[{\"sg\":1,\"ts\":1,\"tt\":0,\"pt\":0,\"tc\":\"YQ\",\"am\":12.35,\"ds\":null");
        verify(repository).insertNdcResponse(200L, rows.bookingRef());
        assertThat(rows.passengers().getFirst()).containsEntry("TRAVELER_ID", 555);
        assertThat(rows.customer()).containsEntry("TRAVELER_ID", "555").containsEntry("CUSTOMER_REF_ID", "555");
    }

    @Test
    void existingTravellerOfTheAgencyIsUpdatedNotDuplicated() {
        when(travellers.findId("o@x.com", "Omar", "AGN1", "BR1")).thenReturn(Optional.of(9));
        writer.saveNew(rows(), HoldBookingRowsBuilderTest.AGENT, LocalDate.of(2027, 1, 10), now);
        verify(travellers).update(eq(9), any(), eq("7"), eq(now));
        verify(travellers, never()).insert(anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    void takenTripHashIsADuplicateBookingAndStopsBeforeTheOrder() {
        doThrow(new DuplicateKeyException("UQ_TRIP_HASH")).when(tripHashes).insert(anyString(), anyInt(), anyString());
        assertThatThrownBy(() -> writer.saveNew(rows(), HoldBookingRowsBuilderTest.AGENT, LocalDate.of(2027, 1, 10), now))
                .isInstanceOf(LegacyErrorModelException.class)
                .hasMessage(HoldBookingWriter.MSG_DUPLICATE_BOOKING).extracting("status").isEqualTo(400);
        verify(repository, never()).insertReturningId(any(), any());
    }

    @Test
    void existingBookingOnTheSameFlightIsADuplicate() {
        when(tripHashes.findBookingsByPassenger(eq("Omar"), eq("Samir"), eq("a1234567"), anyList()))
                .thenReturn(List.of("OLD-REF"));
        when(tripHashes.legExists("2027-01-10", "08:00:00", "OLD-REF")).thenReturn(true);
        assertThatThrownBy(() -> writer.saveNew(rows(), HoldBookingRowsBuilderTest.AGENT, LocalDate.of(2027, 1, 10), now))
                .hasMessage(HoldBookingWriter.MSG_DUPLICATE_BOOKING);
        verifyNoInteractions(travellers);
        verify(tripHashes, never()).insert(anyString(), anyInt(), anyString());
    }

    private HoldBookingWriter.SavedHold saved() {
        return new HoldBookingWriter.SavedHold(100L, 200L, "ORD", "REF", new BigDecimal("128"),
                LocalDate.of(2027, 1, 10), 7);
    }

    @Test
    void holdOutcomeWritesStatus3PnrAndTimeLimit() {
        when(repository.updateBook(eq(200L), any())).thenReturn(1);
        when(repository.findInvoiceTransactionId(200L)).thenReturn(Optional.of(""));
        HoldOutcome hold = new HoldOutcome(3, true, "PNR1", "GDS1", "token-1", LocalDate.of(2026, 12, 5), null, null,
                false);
        writer.applyOutcome(saved(), hold, 42, "node1", LocalDateTime.of(2026, 12, 4, 10, 0));

        ArgumentCaptor<HoldBookingRepository.BookUpdate> update = ArgumentCaptor.forClass(HoldBookingRepository.BookUpdate.class);
        verify(repository).updateBook(eq(200L), update.capture());
        assertThat(update.getValue().bookingStatus()).isEqualTo(3);
        assertThat(update.getValue().transactionStatus()).isZero();
        assertThat(update.getValue().responseOrderId()).isEqualTo("token-1");
        assertThat(update.getValue().lastTicketingDate()).isEqualTo(Timestamp.valueOf("2026-12-05 00:00:00"));
        verify(repository).updateNdcResponse(200L, "token-1");
        verify(repository).updateSegments(eq(200L), eq(3), eq("PNR1"), eq("GDS1"), any());
        verify(repository).updatePaxSegments(200L, 3);
        verify(repository).updateInvoiceAnswered(200L, 42);
        verify(repository).insertLogNote(eq(100L), eq(1), eq(3), eq("Booking has been on hold with PNR Number: GDS1"),
                anyString(), any());
        // more than 10 days to departure: due in three days
        verify(repository).updateOrderStatus(100L, 3, Timestamp.valueOf("2026-12-07 00:00:00"), new BigDecimal("128"));
        verify(repository).updateProductRef(eq(100L), eq("REF"), eq(3), eq(""), eq(7), any());
        verify(repository).insertQueueHistory(eq(100L), eq("REF"), eq(3), eq(7), any());
        verify(repository, never()).insertError(anyLong(), any(), any(), any(), any());
        verify(tripHashes, never()).release(any());
    }

    @Test
    void failedOutcomeWritesStatus4ErrorRowAndReleasesTheTripHash() {
        when(repository.updateBook(eq(200L), any())).thenReturn(1);
        HoldOutcome failed = new HoldOutcome(4, false, null, null, null, null, "NDC-1", "Seat sold out", false);
        writer.applyOutcome(saved(), failed, 42, "node1", LocalDateTime.of(2026, 12, 4, 10, 0));

        verify(repository).updateSegments(eq(200L), eq(4), isNull(), isNull(), any());
        verify(repository, never()).updateInvoiceAnswered(anyLong(), anyInt());
        verify(repository, never()).updateNdcResponse(anyLong(), any());
        verify(repository).insertError(eq(200L), eq("REF"), eq("NDC-1"), eq("Seat sold out"), any());
        verify(repository).insertLogNote(eq(100L), eq(1), eq(4), eq("Booking has been Failed due to Seat sold out"),
                anyString(), any());
        verify(tripHashes).release("REF");
    }

    @Test
    void paymentDueDateFollowsLegacyBands() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 10, 0);
        assertThat(HoldBookingWriter.paymentDueDate(LocalDate.of(2026, 12, 6), now)).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(HoldBookingWriter.paymentDueDate(LocalDate.of(2026, 12, 9), now)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(HoldBookingWriter.paymentDueDate(LocalDate.of(2026, 12, 14), now)).isEqualTo(LocalDate.of(2026, 12, 6));
    }
}
