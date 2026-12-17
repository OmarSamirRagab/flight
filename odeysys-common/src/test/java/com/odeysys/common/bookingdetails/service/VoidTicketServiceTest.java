package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.NdcAfterSalesClient;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.VoidTicketResponse;
import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import com.odeysys.common.bookingdetails.repository.RefundRequestRepository;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.odeysys.common.bookingdetails.service.RefundFixtures.amount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The void, above all what is left behind when something fails before, at or after the supplier. */
class VoidTicketServiceTest {

    private static final Agent AGENT = new Agent(9, "omar", "AGN1", "corr");
    private static final List<Integer> ALL = List.of(1, 2, 3);
    private static final RuntimeException DATABASE_DOWN = new QueryTimeoutException("down");
    private static final SupplierAnswer ALL_VOIDED =
            new SupplierAnswer.Voided(List.of("1760001", "1760002", "1760003"));

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RefundBookingService bookings = mock(RefundBookingService.class);
    private final BookingActionsRepository actions = mock(BookingActionsRepository.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final RefundRequestRepository requestRows = mock(RefundRequestRepository.class);
    private final RefundRequestService requests = mock(RefundRequestService.class);
    private final RefundCreditService credits = mock(RefundCreditService.class);
    private final VoidEligibilityService eligibility = mock(VoidEligibilityService.class);
    private final NdcAfterSalesClient supplier = mock(NdcAfterSalesClient.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final VoidTicketService service = new VoidTicketService(new RefundLock(redis),
            new RefundAccess(bookings, actions, accounts), bookings, requestRows, requests,
            new RefundSettlement(requests, credits, bookings), new RefundIds("W"), eligibility, supplier, settings);

    @BeforeEach
    void aVoidableBooking() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq("refund:lock:R1"), anyString(), eq(RefundLock.EXPIRY))).thenReturn(true);
        when(bookings.header(5)).thenReturn(Optional.of(new Header(5, "R1", "O1", "AGN1", null)));
        load(RefundFixtures.booking("AJet"));
        when(bookings.chargeRule(any(), eq(RefundAction.VOID)))
                .thenReturn(new ChargeRule(1, amount("60"), null, null));
        when(bookings.transactionId(any())).thenReturn("TXN1");
        when(bookings.cancelledPassengers(5)).thenReturn(Set.of(1, 2, 3));
        when(eligibility.isAllowed(any())).thenReturn(true);
        when(supplier.voids("AJet")).thenReturn(true);
        when(supplier.voidTickets(any(), any(), any(), any())).thenReturn(ALL_VOIDED);
        when(accounts.findAssignedCredentials("AGN1", "AJet")).thenReturn(List.of(11, 12));
        when(accounts.findAccount(12)).thenReturn(Optional.of(
                new SupplierAccount(5, "AJet", 2, 12, "X", "USD", 0, 1000, 1000, Map.of())));
        when(settings.isActionEnabled(VoidTicketService.AUTO_VOID)).thenReturn(true);
        when(requests.save(any())).thenReturn(77);
    }

    // ---------------------------------------------------------------- done

    @Test
    void anAutomaticVoidIsCreditedAtOnce() {
        VoidTicketResponse response = service.voidTickets(5, ALL, AGENT);

        assertThat(response.message()).isEqualTo(VoidTicketService.CREDITED);
        assertPayload(response, 2, 60, 1740);
        RefundRequest saved = saved();
        assertThat(saved.status()).isEqualTo(RefundRequest.INITIATED);
        assertThat(saved.automatic()).isTrue();
        assertThat(saved.partial()).isFalse();
        assertThat(saved.refundId()).matches("W-VOID\\d{6}\\w{6}");
        verify(credits).credit(eq(77), eq(saved), any(), eq("TXN1"));
        verify(bookings).setVoidFlag("R1");
        verify(bookings).markVoided("R1", 9);
        verify(redis).execute(eq(RefundLock.RELEASE), eq(List.of("refund:lock:R1")), anyString());
    }

    @Test
    void aVoidThatNeedsApprovalIsNotCredited() {
        when(settings.isActionEnabled(VoidTicketService.AUTO_VOID)).thenReturn(false);
        VoidTicketResponse response = service.voidTickets(5, ALL, AGENT);
        assertThat(response.message()).isEqualTo(VoidTicketService.PENDING);
        assertPayload(response, 6, 60, 1740);
        assertThat(saved().automatic()).isFalse();
        verify(credits, never()).credit(anyInt(), any(), any(), any());
        verify(bookings, never()).markVoided(any(), anyInt());
    }

    @Test
    void onlyThePassengersTheSupplierVoidedAreRefunded() {
        when(supplier.voidTickets(any(), any(), any(), any()))
                .thenReturn(new SupplierAnswer.Voided(List.of("176-0002", "176-0003")));
        when(bookings.cancelledPassengers(5)).thenReturn(Set.of(2, 3));
        assertPayload(service.voidTickets(5, ALL, AGENT), 2, 60, 720);
        assertThat(saved().passengerNos()).containsExactly(2, 3);
        assertThat(saved().partial()).isTrue();
    }

    @Test
    void aPassengerNotFullyVoidedOnReReadGoesToAnAdmin() {
        when(bookings.cancelledPassengers(5)).thenReturn(Set.of(1, 2));
        assertPayload(service.voidTickets(5, ALL, AGENT), 6, 60, 1740);
        assertThat(saved().remarks()).isEqualTo(VoidTicketService.REMARK_PARTLY);
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    // ---------------------------------------------------------------- refused before the supplier

    @Test
    void refusesWithoutCallingTheSupplier() {
        when(bookings.header(6)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.voidTickets(6, ALL, AGENT)).isInstanceOf(NotFoundException.class)
                .hasMessage("Flight booking 6 was not found.");
        assertThatThrownBy(() -> service.voidTickets(5, ALL, new Agent(9, "x", "OTHER", null)))
                .isInstanceOf(LegacyErrorModelException.class);

        when(values.setIfAbsent(any(), any(), any())).thenReturn(false);
        refused(ConflictException.class, RefundLock.ALREADY_IN_PROGRESS);
        when(values.setIfAbsent(any(), any(), any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isSameAs(DATABASE_DOWN);
        verify(supplier, never()).voidTickets(any(), any(), any(), any());
        verify(redis, never()).execute(any(), any(), anyString());
    }

    @Test
    void refusesWhenTheInProgressCheckFails() {
        when(requestRows.passengersWithVoidInProgress("R1", ALL)).thenThrow(DATABASE_DOWN);
        refused(InternalServerException.class, VoidTicketService.CHECK_FAILED);
    }

    @Test
    void refusesWhenTheRefundedCheckFails() {
        when(actions.refundedOrInProgressPassengers("R1")).thenThrow(DATABASE_DOWN);
        refused(InternalServerException.class, VoidTicketService.CHECK_FAILED);
    }

    @Test
    void refusesPassengersInProgressOrRefunded() {
        when(actions.refundedOrInProgressPassengers("R1")).thenReturn(Set.of(2, 8));
        refused(ConflictException.class, String.format(RefundAccess.REFUNDED_OR_IN_PROGRESS, "[2]"));
        when(requestRows.passengersWithVoidInProgress("R1", ALL)).thenReturn(List.of(3));
        refused(ValidationException.class, String.format(VoidTicketService.VOID_IN_PROGRESS, "[3]"));
    }

    @Test
    void refusesABookingThatCannotBeVoided() {
        when(eligibility.isAllowed(any())).thenReturn(false);
        refused(ConflictException.class, VoidTicketService.NOT_AVAILABLE);
        when(eligibility.isAllowed(any())).thenReturn(true);
        load(RefundFixtures.booking("Sabre"));
        refused(ConflictException.class, VoidTicketService.SUPPLIER_NOT_SUPPORTED);
    }

    @Test
    void refusesWhenTheBookingsCredentialIsGone() {
        when(accounts.findAssignedCredentials("AGN1", "AJet")).thenReturn(List.of(11));
        refused(ConflictException.class, RefundAccess.CREDENTIAL_NOT_CONFIGURED);
        when(accounts.findAssignedCredentials("AGN1", "AJet")).thenReturn(List.of());
        refused(ConflictException.class, RefundAccess.SUPPLIER_NOT_CONFIGURED);
    }

    @Test
    void refusesWhenTheChargeCannotBeRead() {
        when(bookings.chargeRule(any(), any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isSameAs(DATABASE_DOWN);
        verify(supplier, never()).voidTickets(any(), any(), any(), any());
    }

    // ---------------------------------------------------------------- the supplier's answer

    @Test
    void aRefusalOfTheSupplierLeavesNothing() {
        when(supplier.voidTickets(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Refused("Too late"));
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isInstanceOf(ConflictException.class)
                .hasMessage("Too late");
        when(supplier.voidTickets(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Refused(null));
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).hasMessage(VoidTicketService.NOT_COMPLETED);
        verify(requests, never()).save(any());
        verify(requests, never()).saveFailed(any());
        verify(bookings, never()).cancelLocally(any(), any(), anyInt());
    }

    @Test
    void anUnknownOutcomeIsRecordedAndNeitherCreditedNorRepeated() {
        when(supplier.voidTickets(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Unknown("HTTP 0"));
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isInstanceOf(InternalServerException.class)
                .hasMessage(VoidTicketService.OUTCOME_UNKNOWN);
        assertThat(leftToAdmin().remarks()).startsWith("SUPPLIER RESULT UNKNOWN").endsWith("HTTP 0");
        verify(supplier, times(1)).voidTickets(any(), any(), any(), any());
        verify(bookings, never()).cancelLocally(any(), any(), anyInt());
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void voidedTicketsOfAnotherBookingAreAnUnknownOutcome() {
        when(supplier.voidTickets(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Voided(List.of("999")));
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).hasMessage(VoidTicketService.OUTCOME_UNKNOWN);
        leftToAdmin();
    }

    // ---------------------------------------------------------------- failures once voided

    @Test
    void aFailedLocalUpdateLeavesARequest() {
        doThrow(DATABASE_DOWN).when(bookings).cancelLocally(any(), any(), anyInt());
        assertPayload(service.voidTickets(5, ALL, AGENT), 8, 60, 1740);
        assertThat(leftToAdmin().remarks()).isEqualTo(VoidTicketService.REMARK_LOCAL_FAILURE);
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void aFailedReReadLeavesARequest() {
        when(bookings.cancelledPassengers(5)).thenThrow(DATABASE_DOWN);
        assertPayload(service.voidTickets(5, ALL, AGENT), 8, 60, 1740);
        leftToAdmin();
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void aFailedSaveIsSavedAgainForAnAdmin() {
        when(requests.save(any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isInstanceOf(InternalServerException.class)
                .hasMessage(VoidTicketService.CREDIT_FAILED);
        RefundRequest left = leftToAdmin();
        assertThat(left.refundId()).isEqualTo(saved().refundId());
        assertThat(left.automatic()).isFalse();
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void whenNothingCanBeSavedTheAgentIsToldToContactSupport() {
        when(requests.save(any())).thenThrow(DATABASE_DOWN);
        when(requests.saveFailed(any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).hasMessage(VoidTicketService.NOT_RECORDED);
        doThrow(DATABASE_DOWN).when(bookings).cancelLocally(any(), any(), anyInt());
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).hasMessage(VoidTicketService.NOT_RECORDED);
        verify(redis, times(2)).execute(any(), any(), anyString());
    }

    @Test
    void aFailedCreditLeavesTheRequestToAnAdmin() {
        doThrow(DATABASE_DOWN).when(credits).credit(anyInt(), any(), any(), any());
        when(requests.creditFailed(eq(77), any())).thenReturn(RefundRequest.SYSTEM_FAILED);
        VoidTicketResponse response = service.voidTickets(5, ALL, AGENT);
        assertThat(response.message()).isEqualTo(VoidTicketService.CREDIT_FAILED);
        assertPayload(response, 8, 60, 1740);
        verify(credits, times(1)).credit(anyInt(), any(), any(), any());
        verify(bookings, never()).markVoided(any(), anyInt());
    }

    @Test
    void aFailedCreditWhoseStatusCannotBeUpdatedStaysVisible() {
        doThrow(DATABASE_DOWN).when(credits).credit(anyInt(), any(), any(), any());
        when(requests.creditFailed(anyInt(), any())).thenThrow(DATABASE_DOWN);
        assertPayload(service.voidTickets(5, ALL, AGENT), 8, 60, 1740);
    }

    @Test
    void aFailedVoidFlagOrStatusDoesNotHideTheCredit() {
        doThrow(DATABASE_DOWN).when(bookings).setVoidFlag(any());
        doThrow(DATABASE_DOWN).when(bookings).markVoided(any(), anyInt());
        when(redis.execute(any(), any(), anyString())).thenThrow(DATABASE_DOWN);
        assertPayload(service.voidTickets(5, ALL, AGENT), 2, 60, 1740);
    }

    // ---------------------------------------------------------------- helpers

    private void load(RefundBooking booking) {
        when(bookings.load(any())).thenReturn(booking);
    }

    private void refused(Class<? extends Throwable> type, String message) {
        assertThatThrownBy(() -> service.voidTickets(5, ALL, AGENT)).isInstanceOf(type).hasMessage(message);
        verify(supplier, never()).voidTickets(any(), any(), any(), any());
        verify(requests, never()).save(any());
    }

    private RefundRequest saved() {
        ArgumentCaptor<RefundRequest> request = ArgumentCaptor.forClass(RefundRequest.class);
        verify(requests).save(request.capture());
        return request.getValue();
    }

    private RefundRequest leftToAdmin() {
        ArgumentCaptor<RefundRequest> request = ArgumentCaptor.forClass(RefundRequest.class);
        verify(requests).saveFailed(request.capture());
        assertThat(request.getValue().status()).isEqualTo(RefundRequest.SYSTEM_FAILED);
        return request.getValue();
    }

    private static void assertPayload(VoidTicketResponse response, int status, double charge, double credit) {
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.payload().requestStatus()).isEqualTo(status);
        assertThat(response.payload().voidCharge().amount()).isEqualTo(charge);
        assertThat(response.payload().creditAmount().amount()).isEqualTo(credit);
        assertThat(response.payload().creditAmount().currency()).isEqualTo("AED");
    }
}
