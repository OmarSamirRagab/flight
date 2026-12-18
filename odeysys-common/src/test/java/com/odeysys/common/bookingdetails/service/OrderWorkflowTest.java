package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.DepartureRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.OrderRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.ProductRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.RuleHours;
import com.odeysys.common.bookingdetails.service.OrderLockService.LockResponse;
import com.odeysys.common.bookingdetails.service.OrderNotesService.Agent;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Request notes and lock of an order. */
class OrderWorkflowTest {

    private static final Agent AGENT = new Agent(42, 3, "AGN1", "60");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 12, 0);

    private final OrderWorkflowRepository repository = mock(OrderWorkflowRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final OrderNotesService notes = new OrderNotesService(repository);
    private final OrderLockService locks = new OrderLockService(repository, users, settings);

    @BeforeEach
    void order() {
        order(0, 0);
        products(new ProductRow("R1", 2, 6, 0, 0, null));
        when(repository.departures("O1", "R1")).thenReturn(List.of());
        when(repository.airportCountryId("DXB")).thenReturn(Optional.of(1));
        when(repository.airportCountryId("AUH")).thenReturn(Optional.of(1));
        when(repository.airportCountryId("CAI")).thenReturn(Optional.of(2));
        when(users.findById(any())).thenReturn(Optional.empty());
        when(settings.getValue(BookingDetailsService.LOCK_DURATION_MINUTES)).thenReturn(Optional.of("5"));
    }

    @Test
    void noteQueuesTheOrderAndKeepsTheEarlierStatus() {
        assertThat(notes.add(9, List.of("R1", "R1"), 13, "please void", AGENT)).isEmpty();

        verify(repository).insertNote(eq(9), eq(13), eq(3), eq("please void"), anyString(), eq(42), eq(15), eq("R1"),
                any());
        verify(repository).insertQueueHistory(eq(9), eq("R1"), eq(15), eq(42), any());
        verify(repository).updateProductStatus(eq(9), eq("R1"), eq(2), eq(15), eq(4), eq(42), any());
        verify(repository).queueOrder(eq(9), eq(15), any());
    }

    @Test
    void refusedCancellationWritesNothing() {
        when(repository.departures("O1", "R1"))
                .thenReturn(List.of(new DepartureRow("DXB", "CAI", "MS", "2026-12-20", "10:00:00")));

        assertThat(notes.add(9, List.of("R1"), 10, "cancel", AGENT)).contains(OrderNotesService.HOURS_NOT_MAPPED);
        verify(repository, never()).queueOrder(anyInt(), anyInt(), any());
    }

    @Test
    void cancellationHours() {
        when(repository.cancellationHours("MS", "60")).thenReturn(Optional.of(new RuleHours("24", "48")));

        // domestic journeys use INT_VALUE, international ones DOM_VALUE
        assertThat(refusal("DXB", "AUH", "2026-12-17", "12:00:00")).isEmpty();
        assertThat(refusal("DXB", "AUH", "2026-12-17", "11:59")).get().asString().contains("limit of 24 hrs");
        assertThat(refusal("DXB", "CAI", "2026-12-17", "12:00:00")).get().asString().contains("limit of 48 hrs");
        assertThat(refusal("DXB", "CAI", "2026-12-18", "12:00:00")).isEmpty();
        assertThat(refusal("DXB", "CAI", "20DEC", "x")).isPresent();
        assertThat(refusal("DXB", "ZZZ", "2026-12-30", "12:00")).contains(OrderNotesService.HOURS_NOT_MAPPED);
    }

    @Test
    void notesOfAnotherAgencyOrBookingAreRefused() {
        Agent other = new Agent(42, 3, "AGN9", "60");
        assertUnauthorized(() -> notes.add(9, List.of("R1"), 13, "x", other));
        assertUnauthorized(() -> notes.add(9, List.of("R2"), 13, "x", AGENT));
        assertUnauthorized(() -> notes.add(null, List.of("R1"), 13, "x", AGENT));
        assertUnauthorized(() -> notes.withdraw(9, 1, "R1", other));
        assertThatThrownBy(() -> notes.add(9, List.of(), 13, "x", AGENT))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void withdrawnNoteGivesTheStatusBackOnce() {
        assertThat(notes.withdraw(9, 1, "R1", AGENT)).isFalse();
        when(repository.hasNotes(9)).thenReturn(true);
        assertThat(notes.withdraw(9, 1, "R1", AGENT)).isTrue();
        verify(repository, never()).updateProductStatus(anyInt(), any(), anyInt(), anyInt(), anyInt(), anyInt(), any());

        when(repository.closeNote(9, 1, "R1", 42)).thenReturn(true);
        assertThat(notes.withdraw(9, 1, "R1", AGENT)).isTrue();
        verify(repository).updateProductStatus(eq(9), eq("R1"), eq(6), eq(6), eq(6), eq(42), any());
        verify(repository).insertQueueHistory(eq(9), eq("R1"), eq(6), eq(42), any());
    }

    @Test
    void orderLockSwitches() {
        LockResponse taken = locks.toggle("O1", null, 42, "AGN1");
        assertThat(taken.locked()).isTrue();
        assertThat(taken.canReleaseLock()).isTrue();
        assertThat(taken.lockDurationMinutes()).isEqualTo(5);
        verify(repository).updateProductLock(eq(9), eq("R1"), eq(1), eq(42), any());
        verify(repository).updateOrderLock(eq(9), eq(1), eq(42), any());

        order(1, 42);
        LockResponse released = locks.toggle("O1", "", 42, "AGN1");
        assertThat(released.locked()).isFalse();
        assertThat(released.canReleaseLock()).isFalse();
        assertThat(released.lockDurationMinutes()).isNull();
    }

    @Test
    void lockHeldByAnotherUser() {
        order(1, 77);
        assertThatThrownBy(() -> locks.toggle("O1", null, 42, "AGN1")).isInstanceOf(ConflictException.class)
                .hasMessage(OrderLockService.HELD_BY_ANOTHER_USER);
        assertThatThrownBy(() -> locks.toggle("O1", "R1", 42, "AGN1")).hasMessage(OrderLockService.ORDER_LOCKED);
        assertThat(locks.toggle("O1", null, 1, "AGN1").locked()).isFalse(); // super admin

        order(0, 0);
        products(new ProductRow("R1", 2, 6, 1, 77, null));
        assertThatThrownBy(() -> locks.toggle("O1", null, 42, "AGN1")).isInstanceOf(ConflictException.class)
                .hasMessageContaining("R1");
    }

    @Test
    void lockNeedsAnOwnOrder() {
        assertUnauthorized(() -> locks.toggle("O1", null, 42, "AGN9"));
        assertUnauthorized(() -> locks.toggle("O1", "R2", 42, "AGN1"));
        assertThatThrownBy(() -> locks.toggle("", null, 42, "AGN1")).hasMessage(OrderLockService.INVALID_ORDER_ID);
        verify(repository, never()).updateOrderLock(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    void adminLocksAnOrderOfAnyAgency() {
        assertThat(locks.toggleAsAdmin("O1", null, 42).locked()).isTrue();
        verify(repository).updateOrderLock(eq(9), eq(1), eq(42), any());

        order(1, 77); // the other rules stay
        assertThatThrownBy(() -> locks.toggleAsAdmin("O1", null, 42)).hasMessage(OrderLockService.HELD_BY_ANOTHER_USER);
        assertThat(locks.toggleAsAdmin("O1", null, 1).locked()).isFalse();
    }

    private Optional<String> refusal(String from, String to, String date, String time) {
        return notes.refusal(List.of(new DepartureRow(from, to, "MS", date, time)), "60", NOW);
    }

    private void order(int lockedStatus, int lockedBy) {
        Optional<OrderRow> row = Optional.of(new OrderRow(9, "O1", "AGN1", 0, lockedStatus, lockedBy, null, 4));
        when(repository.lockOrder("O1")).thenReturn(row);
        when(repository.lockOrder(9)).thenReturn(row);
    }

    private void products(ProductRow... rows) {
        when(repository.products(9)).thenReturn(List.of(rows));
    }

    private static void assertUnauthorized(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(401));
    }
}
