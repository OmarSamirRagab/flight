package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.AfterSalesClient;
import com.odeysys.common.bookingdetails.client.QuoteAnswer;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.CancelAndRefundResponse;
import com.odeysys.common.bookingdetails.dto.RefundQuoteResponse;
import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.legacy.LegacyApiException;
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

import java.math.BigDecimal;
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

/** Quote and refund; amounts in the supplier currency are doubled by the booking's exchange rate. */
class OnlineRefundServiceTest {

    private static final Agent AGENT = new Agent(9, "omar", "AGN1", "corr");
    private static final List<Integer> ALL = List.of(1, 2, 3);
    private static final RuntimeException DATABASE_DOWN = new QueryTimeoutException("down");

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RefundBookingService bookings = mock(RefundBookingService.class);
    private final BookingDetailsRepository details = mock(BookingDetailsRepository.class);
    private final BookingActionsRepository actions = mock(BookingActionsRepository.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final RefundRequestService requests = mock(RefundRequestService.class);
    private final RefundCreditService credits = mock(RefundCreditService.class);
    private final AfterSalesClient client = mock(AfterSalesClient.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final OnlineRefundService service = new OnlineRefundService(new RefundLock(redis),
            new RefundAccess(bookings, actions, accounts), bookings, details, actions,
            new RefundSettlement(requests, credits, bookings), new RefundIds("W"), List.of(client), settings);

    @BeforeEach
    void aRefundableBooking() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq("refund:lock:R1"), anyString(), any())).thenReturn(true);
        when(bookings.header(5)).thenReturn(Optional.of(new Header(5, "R1", "O1", "AGN1", null)));
        when(bookings.load(any())).thenReturn(RefundFixtures.booking("AJet"));
        when(bookings.chargeRule(any(), eq(RefundAction.REFUND)))
                .thenReturn(new ChargeRule(2, amount("40"), amount("25.5"), null));
        when(bookings.transactionId(any())).thenReturn("TXN1");
        when(bookings.cancelledPassengers(5)).thenReturn(Set.of(1, 2, 3));
        when(details.agentOrder("O1")).thenReturn(Optional.of(new AgentOrderRow(50, "O1", "AGN1", null, 0, null,
                null, 2, 1, 9, null)));
        when(client.refunds("AJet")).thenReturn(true);
        when(client.refund(any(), any(), any(), any()))
                .thenReturn(new SupplierAnswer.Refunded(amount("750"), amount("175"), true));
        when(accounts.findAssignedCredentials("AGN1", "AJet")).thenReturn(List.of(12));
        when(accounts.findAccount(12)).thenReturn(Optional.of(
                new SupplierAccount(5, "AJet", 2, 12, "X", "USD", 0, 1000, 1000, Map.of())));
        when(settings.isActionEnabled(OnlineRefundService.AUTO_REFUND)).thenReturn(true);
        when(requests.save(any())).thenReturn(77);
    }

    // ---------------------------------------------------------------- quote

    @Test
    void quoteConvertsTheSuppliersAmountsAndAddsDiscountAndCharge() {
        when(client.quote(any(), any(), eq(ALL), any())).thenReturn(new QuoteAnswer("P", "REFUND", "tok",
                amount("900"), amount("750"), amount("150"), List.of(), "soon", null, 200));

        RefundQuoteResponse response = service.quote(5, "R1", ALL, AGENT);

        assertThat(response.success()).isTrue();
        assertThat(response.status()).isEqualTo("200");
        RefundQuoteResponse.Quote quote = response.quote();
        assertThat(quote.originalAmount().amount()).isEqualTo(1800);
        assertThat(quote.moneyBackAmount().amount()).isEqualTo(1500);
        assertThat(quote.cancellationPenalty().amount()).isEqualTo(300);
        assertThat(quote.discount().amount()).isEqualTo(50);
        assertThat(quote.cancellationCharge().amount()).isEqualTo(65.5);
        assertThat(quote.netRefundAmount().amount()).isEqualTo(1384.5);
        assertThat(quote.netRefundAmount().currency()).isEqualTo("AED");
        assertThat(quote.passengerOriginalData()).extracting(RefundQuoteResponse.PassengerData::passengerName)
                .containsExactly("First1 Last1", "First2 Last2", "First3 Last3");
        assertThat(quote.passengerOriginalData().getFirst().ticketNumber()).isEqualTo("176-0001");
    }

    @Test
    void aSupplierErrorIsAnUnsuccessfulQuote() {
        when(client.quote(any(), any(), any(), any())).thenReturn(new QuoteAnswer(null, null, null, null, null, null,
                List.of(), null, "Not refundable", 409));
        RefundQuoteResponse response = service.quote(5, "R1", ALL, AGENT);
        assertThat(response).isEqualTo(new RefundQuoteResponse(null, "Not refundable", "409", false));
    }

    @Test
    void quoteRefusals() {
        assertThatThrownBy(() -> service.quote(5, "R2", ALL, AGENT)).isInstanceOf(LegacyErrorModelException.class);
        when(actions.refundedOrInProgressPassengers("R1")).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(() -> service.quote(5, "R1", ALL, AGENT)).isInstanceOf(InternalServerException.class)
                .hasMessage(OnlineRefundService.CHECK_FAILED);
        verify(client, never()).quote(any(), any(), any(), any());
    }

    // ---------------------------------------------------------------- refund

    @Test
    void anAutomaticRefundIsCredited() {
        CancelAndRefundResponse response = refund();

        assertThat(response).isEqualTo(new CancelAndRefundResponse(
                new com.odeysys.common.bookingdetails.dto.RefundMoney(1384.5, "AED"), 2, null, 200, true));
        RefundRequest saved = saved();
        assertThat(saved.refundId()).matches("W-REFN\\d{6}\\w{6}");
        assertThat(saved.amounts().penalty()).isEqualByComparingTo("350");
        assertThat(saved.amounts().booking()).isEqualByComparingTo("1850");
        verify(bookings).cancelLocally(any(), any(), eq(9));
        verify(credits).credit(eq(77), eq(saved), any(), eq("TXN1"));
        verify(bookings, never()).markVoided(any(), anyInt());
        verify(redis).execute(eq(RefundLock.RELEASE), eq(List.of("refund:lock:R1")), anyString());
    }

    @Test
    void aRefundThatNeedsApprovalIsNotCredited() {
        when(settings.isActionEnabled(OnlineRefundService.AUTO_REFUND)).thenReturn(false);
        assertThat(refund().autoRefundStatus()).isEqualTo(RefundRequest.PENDING_APPROVAL);
        verify(credits, never()).credit(anyInt(), any(), any(), any());
        RefundRequest saved = saved();
        verify(requests).auditRefund("omar", saved, false);
    }

    @Test
    void refusalsBeforeTheSupplier() {
        when(values.setIfAbsent(any(), any(), any())).thenReturn(false);
        refused(ConflictException.class, RefundLock.ALREADY_IN_PROGRESS);
        when(values.setIfAbsent(any(), any(), any())).thenReturn(true);
        when(details.agentOrder("O1")).thenReturn(Optional.of(new AgentOrderRow(50, "O1", "AGN1", null, 0, null,
                null, 2, 1, 8, null)));
        refused(ConflictException.class, OnlineRefundService.LOCK_HELD);
        when(details.agentOrder("O1")).thenReturn(Optional.empty());
        refused(ConflictException.class, OnlineRefundService.LOCK_RELEASED);
    }

    @Test
    void refusesWhenAChecksFails() {
        when(actions.isReissueRelated("R1")).thenThrow(DATABASE_DOWN);
        refused(InternalServerException.class, OnlineRefundService.CHECK_FAILED);
        when(actions.refundedOrInProgressPassengers("R1")).thenThrow(DATABASE_DOWN);
        refused(InternalServerException.class, OnlineRefundService.CHECK_FAILED);
    }

    @Test
    void aSupplierRefusalLeavesNothing() {
        when(client.refund(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Refused("Expired"));
        assertThatThrownBy(this::refund).isInstanceOf(LegacyApiException.class).hasMessage("Refund failed : Expired");
        when(client.refund(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Refused(null));
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.NOT_COMPLETED);
        verify(requests, never()).save(any());
        verify(requests, never()).saveFailed(any());
    }

    @Test
    void anUnknownOutcomeIsRecordedOnceAndNotCredited() {
        when(client.refund(any(), any(), any(), any())).thenReturn(new SupplierAnswer.Unknown("HTTP 504"));
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.OUTCOME_UNKNOWN);
        assertThat(leftToAdmin().remarks()).startsWith("SUPPLIER RESULT UNKNOWN").endsWith("HTTP 504");
        verify(client, times(1)).refund(any(), any(), any(), any());
        verify(bookings, never()).cancelLocally(any(), any(), anyInt());
    }

    @Test
    void failuresAfterTheRefundLeaveARequest() {
        doThrow(DATABASE_DOWN).when(bookings).cancelLocally(any(), any(), anyInt());
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.PENDING_AFTER_CANCEL);
        assertThat(leftToAdmin().remarks()).isEqualTo(OnlineRefundService.REMARK_LOCAL_FAILURE);
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void aFailedSaveOrCreditStaysWithAnAdmin() {
        doThrow(DATABASE_DOWN).when(credits).credit(anyInt(), any(), any(), any());
        when(requests.creditFailed(eq(77), any())).thenReturn(RefundRequest.SYSTEM_FAILED);
        assertThat(refund().autoRefundStatus()).isEqualTo(RefundRequest.SYSTEM_FAILED);

        when(requests.save(any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.PENDING_AFTER_CANCEL);
        when(requests.saveFailed(any())).thenThrow(DATABASE_DOWN);
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.NOT_RECORDED);
    }

    @Test
    void aPassengerStillActiveAfterTheRefundGoesToAnAdmin() {
        when(bookings.cancelledPassengers(5)).thenReturn(Set.of(1, 2));
        assertThat(refund().autoRefundStatus()).isEqualTo(RefundRequest.PENDING_APPROVAL);
        assertThat(saved().remarks()).isEqualTo(OnlineRefundService.REMARK_PARTLY);
        verify(credits, never()).credit(anyInt(), any(), any(), any());
    }

    @Test
    void refundedWithoutAmountsGoesToAnAdmin() {
        when(client.refund(any(), any(), any(), any()))
                .thenReturn(new SupplierAnswer.Refunded(BigDecimal.ZERO, BigDecimal.ZERO, false));
        assertThatThrownBy(this::refund).hasMessage(OnlineRefundService.PENDING_AFTER_CANCEL);
        assertThat(leftToAdmin().remarks()).isEqualTo(OnlineRefundService.REMARK_NO_AMOUNTS);
    }

    private CancelAndRefundResponse refund() {
        return service.refund(5, "R1", "O1", "tok", ALL, AGENT);
    }

    private void refused(Class<? extends Throwable> type, String message) {
        assertThatThrownBy(this::refund).isInstanceOf(type).hasMessage(message);
        verify(client, never()).refund(any(), any(), any(), any());
    }

    private RefundRequest saved() {
        ArgumentCaptor<RefundRequest> request = ArgumentCaptor.forClass(RefundRequest.class);
        verify(requests).save(request.capture());
        return request.getValue();
    }

    private RefundRequest leftToAdmin() {
        ArgumentCaptor<RefundRequest> request = ArgumentCaptor.forClass(RefundRequest.class);
        verify(requests).saveFailed(request.capture());
        return request.getValue();
    }
}
