package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.ReleasePnrRepository;
import com.odeysys.common.bookingdetails.repository.ReleasePnrRepository.ReleasedPnr;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class SupplierRecordServiceTest {

    private static final SupplierRecordService.Agent AGENT =
            new SupplierRecordService.Agent(7, "mona", 1, "AGN1", 40, 3);
    private static final SupplierAccount ACCOUNT =
            new SupplierAccount(1, "Galileo", 1, 42, "GAL", "EGP", 0, 1, 1, Map.of());

    private final BookingDetailsRepository bookings = mock(BookingDetailsRepository.class);
    private final ReleasePnrRepository repository = mock(ReleasePnrRepository.class);
    private final OrderWorkflowRepository orders = mock(OrderWorkflowRepository.class);
    private final BookingActionsService actions = mock(BookingActionsService.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final SupplierRecordConnector galileo = mock(SupplierRecordConnector.class);
    private final UserRepository users = mock(UserRepository.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final SupplierRecordService service = new SupplierRecordService(bookings, repository, orders, actions,
            accounts, List.of(galileo), users, redis);

    @BeforeEach
    void setUp() {
        when(galileo.supports(anyString())).thenAnswer(call -> "Galileo".equalsIgnoreCase(call.getArgument(0)));
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        when(repository.orderId(5)).thenReturn(Optional.of("ORD1"));
        when(repository.universalRecordLocator(5)).thenReturn(Optional.of("UR1"));
        when(bookings.segments(any())).thenReturn(List.of(new SegmentRow(5, 1, "CAI", "DXB", null, "Y", 1, "AP", "SP1",
                null, 12)));
        when(bookings.invoices(any())).thenReturn(List.of(new InvoiceRow(5, "INV", 42)));
        when(bookings.agentOrder("ORD1")).thenReturn(Optional.of(new AgentOrderRow(9, "ORD1", "AGN1", "BR1", 1, "EGP",
                null, 2, 0, 0, null)));
        when(accounts.findAssignedCredentials("AGN1", "Galileo")).thenReturn(List.of(42));
        when(accounts.findAccount(42)).thenReturn(Optional.of(ACCOUNT));
        when(actions.isReleasePnrAllowed(any())).thenReturn(true);
        booking("Galileo");
    }

    @Test
    void releasesOnceAndRecordsIt() {
        when(galileo.release(ACCOUNT, "SP1", "UR1")).thenReturn(new SupplierAnswer.Voided(List.of()));

        assertThat(service.release(5, AGENT)).isEqualTo(ActionResponse.of(0, "PNR Released Successfully..!!", false));

        verify(repository).saveReleased(eq(new ReleasedPnr("BR-1", "ORD1", "SP1", "mona", "Galileo", 3, 40, "Portal")),
                eq(7), any());
        verify(values).setIfAbsent(eq("concurrency:lock:release-pnr:5"), anyString(), any());
        verify(redis).execute(any(), eq(List.of("concurrency:lock:release-pnr:5")), any());
    }

    @Test
    void aReleaseThatCannotBeRecordedSaysSo() {
        when(galileo.release(ACCOUNT, "SP1", "UR1")).thenReturn(new SupplierAnswer.Voided(List.of()));
        doThrow(new IllegalStateException("db")).when(repository).saveReleased(any(), anyInt(), any());

        assertThat(service.release(5, AGENT))
                .isEqualTo(ActionResponse.of(0, SupplierRecordService.NOT_RECORDED, false));
    }

    @Test
    void anUnknownOutcomeIsNotedAndNotRepeated() {
        when(galileo.release(ACCOUNT, "SP1", "UR1")).thenReturn(new SupplierAnswer.Unknown("timeout"));

        ActionResponse answer = service.release(5, AGENT);

        assertThat(answer.haveError()).isTrue();
        assertThat(answer.message()).isEqualTo(SupplierRecordService.UNKNOWN);
        verify(galileo, times(1)).release(any(), any(), any());
        verify(orders).insertNote(eq(9), eq(0), eq(1), contains("SP1"), anyString(), eq(7), eq(0), eq("BR-1"), any());
        verify(repository, never()).saveReleased(any(), anyInt(), any());
    }

    @Test
    void aRefusalShowsTheSuppliersText() {
        when(galileo.release(ACCOUNT, "SP1", "UR1")).thenReturn(new SupplierAnswer.Refused("TICKETED"));
        assertThat(service.release(5, AGENT)).isEqualTo(ActionResponse.of(0, "TICKETED", true));
        when(galileo.release(ACCOUNT, "SP1", "UR1")).thenReturn(new SupplierAnswer.Refused(null));
        assertThat(service.release(5, AGENT)).isEqualTo(ActionResponse.of(0, SupplierRecordService.FAILED, true));
    }

    @Test
    void refusesBeforeTheSupplierIsCalled() {
        assertThatThrownBy(() -> service.release(null, AGENT)).isInstanceOf(NotFoundException.class)
                .hasMessage("Flight booking null was not found.");
        assertThatThrownBy(() -> service.release(6, AGENT)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.release(5, new SupplierRecordService.Agent(7, "x", 1, "AGN2", 1, 1)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        when(actions.isReleasePnrAllowed(any())).thenReturn(false);
        assertThatThrownBy(() -> service.release(5, AGENT)).isInstanceOf(ConflictException.class)
                .hasMessage(SupplierRecordService.NOT_ALLOWED);
        when(values.setIfAbsent(anyString(), anyString(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.release(5, AGENT)).hasMessage(SupplierRecordService.IN_PROGRESS);
        neverCalled();
    }

    @Test
    void otherSuppliersAndMissingCredentialsAreNotCalled() {
        when(accounts.findAssignedCredentials("AGN1", "Galileo")).thenReturn(List.of(1));
        assertThat(service.release(5, AGENT).haveError()).isTrue();
        booking("Sabre");
        assertThatThrownBy(() -> service.release(5, AGENT)).isInstanceOf(ConflictException.class)
                .hasMessage("Releasing a PNR is not available yet for Sabre bookings.");
        neverCalled();
    }

    @Test
    void timeLimitOfTheBookingWithThatPnr() {
        TimeLimitResponse limit = new TimeLimitResponse("a", "b", "c");
        when(galileo.timeLimit(ACCOUNT, "SP1")).thenReturn(Optional.of(limit));

        assertThat(service.timeLimit("ORD1", "SP1", "AGN1")).isEqualTo(limit);
        assertThat(service.timeLimit("ORD1", "OTHER", "AGN1")).isEqualTo(TimeLimitResponse.NONE);
        assertThat(service.timeLimit("ORD1", null, "AGN1")).isEqualTo(TimeLimitResponse.NONE);
        booking("NDCGal");
        assertThat(service.timeLimit("ORD1", "SP1", "AGN1")).isEqualTo(TimeLimitResponse.NONE);
        booking("Sabre");
        assertThatThrownBy(() -> service.timeLimit("ORD1", "SP1", "AGN1")).isInstanceOf(ConflictException.class);
    }

    @Test
    void withoutAConnectorTheSupplierIsNotAvailable() {
        SupplierRecordService bare = new SupplierRecordService(bookings, repository, orders, actions, accounts,
                List.of(), users, redis);

        assertThat(bare.timeLimit("ORD1", "SP1", "AGN1")).isEqualTo(TimeLimitResponse.NONE);
        assertThatThrownBy(() -> bare.release(5, AGENT)).isInstanceOf(ConflictException.class)
                .hasMessage("Releasing a PNR is not available yet for Galileo bookings.");
        neverCalled();
    }

    @Test
    void aBookingWithoutRecordLocatorIsLeftToTheConnector() {
        when(repository.universalRecordLocator(5)).thenReturn(Optional.empty());
        when(galileo.release(ACCOUNT, "SP1", null)).thenReturn(new SupplierAnswer.Refused(null));

        assertThat(service.release(5, AGENT)).isEqualTo(ActionResponse.of(0, SupplierRecordService.FAILED, true));
    }

    @Test
    void timeLimitOnlyForTheOwnAgency() {
        assertThatThrownBy(() -> service.timeLimit("ORD1", "SP1", "AGN2"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        assertThatThrownBy(() -> service.timeLimit(" ", "SP1", "AGN1"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        neverCalled();
    }

    /** Only asked which suppliers it serves. */
    private void neverCalled() {
        verify(galileo, never()).release(any(), any(), any());
        verify(galileo, never()).timeLimit(any(), any());
    }

    private void booking(String supplier) {
        when(bookings.flightBooks("ORD1")).thenReturn(List.of(new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI",
                "DXB", 1, 1, 12, 0, "EGP", null, null, 7, supplier, false, null)));
    }
}
