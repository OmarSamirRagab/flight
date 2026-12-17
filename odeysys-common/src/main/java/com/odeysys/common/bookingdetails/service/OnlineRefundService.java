package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.AfterSalesClient;
import com.odeysys.common.bookingdetails.client.QuoteAnswer;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.CancelAndRefundResponse;
import com.odeysys.common.bookingdetails.dto.RefundMoney;
import com.odeysys.common.bookingdetails.dto.RefundQuoteResponse;
import com.odeysys.common.bookingdetails.dto.RefundQuoteResponse.PassengerData;
import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ProductRefRow;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * {@code POST quote/ticket} and {@code POST cancel/refund}: port of legacy {@code PnrQueryServiceImpl.quoteTicket},
 * {@code cancelAndRefundTicket} and {@code AutoRefundServiceImpl}. The refund cancels at the supplier, then records
 * the request and credits it ({@code AGENCY_AUTO_REFUND_ENABLED}) or leaves it for approval; after the supplier has
 * refunded, every failure leaves a request an admin can see.
 */
@Slf4j
@Service
public class OnlineRefundService {

    static final String AUTO_REFUND = "AGENCY_AUTO_REFUND_ENABLED";
    static final String NOT_REFUNDABLE = "This booking cannot be cancelled and refunded in its current status.";
    static final String REISSUED = "Online refund is not available for a reissued booking.";
    static final String NO_SERVICE = "Online refund is not available for this supplier.";
    static final String NO_RATE = "The booking has no exchange rate, so the refund cannot be calculated. "
            + "Please contact support.";
    static final String CHECK_FAILED = "The refund could not be checked. Please try again later.";
    static final String LOCK_RELEASED =
            "Wonder’s Super Admin has releases your lock and refund wasn’t executed.Please try again";
    static final String LOCK_HELD = "Another user currently holds the Cancel & Void lock. Please try again after the "
            + "lock is released.";
    static final String NOT_COMPLETED = "The supplier did not confirm the refund. Please check the booking status "
            + "with the supplier before trying again.";
    static final String OUTCOME_UNKNOWN = "The cancellation result from the supplier is unknown. Please check the "
            + "booking status with the supplier before trying again.";
    static final String PENDING_AFTER_CANCEL = "The ticket was cancelled but the refund could not be completed. It "
            + "has been sent for review and will be processed by support.";
    static final String NOT_RECORDED =
            "The ticket was cancelled but the refund could not be recorded. Please contact support.";
    static final String REMARK_UNKNOWN = "SUPPLIER RESULT UNKNOWN, amounts not known: check the refund with the "
            + "supplier before approving. ";
    static final String REMARK_NO_AMOUNTS = "The supplier sent no amounts: check them before approving.";
    static final String REMARK_LOCAL_FAILURE = "Refunded at the supplier, but the booking was not updated.";
    static final String REMARK_PARTLY = "Check the amount: not every ticket of these passengers was cancelled.";
    /** Booked, partially cancelled, partially voided. */
    private static final Set<Integer> REFUNDABLE = Set.of(2, 9, 30);
    private static final int LOCKED = 1;

    private final RefundLock lock;
    private final RefundAccess access;
    private final RefundBookingService bookings;
    private final BookingDetailsRepository details;
    private final BookingActionsRepository actions;
    private final RefundSettlement settlement;
    private final RefundIds ids;
    private final List<AfterSalesClient> clients;
    private final SystemSettingService settings;

    @SuppressWarnings("java:S107")
    public OnlineRefundService(RefundLock lock, RefundAccess access, RefundBookingService bookings,
                               BookingDetailsRepository details, BookingActionsRepository actions,
                               RefundSettlement settlement, RefundIds ids, List<AfterSalesClient> clients,
                               SystemSettingService settings) {
        this.lock = lock;
        this.access = access;
        this.bookings = bookings;
        this.details = details;
        this.actions = actions;
        this.settlement = settlement;
        this.ids = ids;
        this.clients = clients;
        this.settings = settings;
    }

    // ---------------------------------------------------------------- quote

    public RefundQuoteResponse quote(int flightId, String bookingRef, List<Integer> passengerNos, Agent agent) {
        Header header = header(flightId, bookingRef, null, agent);
        RefundBooking booking = bookings.load(header);
        VoidPassengerChecks.noDuplicates(passengerNos);
        VoidPassengerChecks.inBooking(booking, passengerNos);
        access.notRefundedOrInProgress(booking.bookingRef(), passengerNos, CHECK_FAILED);
        if (!REFUNDABLE.contains(booking.book().bookingStatus())) {
            throw new ConflictException(NOT_REFUNDABLE);
        }
        AfterSalesClient client = client(booking);
        BigDecimal rate = rate(booking);
        SupplierAccount account = access.account(booking);
        QuoteAnswer answer = client.quote(account, booking, passengerNos, agent.correlationId());
        if (answer.isFailed()) {
            return new RefundQuoteResponse(null, answer.error(), String.valueOf(answer.errorStatus()), false);
        }
        String currency = booking.book().currency();
        BigDecimal discount = RefundCalculator.discount(booking, passengerNos);
        BigDecimal charge = RefundCalculator.charge(booking, passengerNos,
                bookings.chargeRule(booking, RefundAction.REFUND));
        BigDecimal moneyBack = answer.moneyBack().multiply(rate);
        List<PassengerData> passengers = answer.passengers().isEmpty()
                ? passengerNos.stream().sorted().distinct().map(no -> passenger(booking, no, null, null, null, null))
                .flatMap(Optional::stream).toList()
                : answer.passengers().stream().map(p -> passenger(booking, p.passengerNo(), p.ticketNumber(),
                        money(p.original(), rate, currency), money(p.refund(), rate, currency),
                        money(p.penalty(), rate, currency)).orElse(new PassengerData(p.ticketNumber(),
                        money(p.original(), rate, currency), money(p.refund(), rate, currency),
                        money(p.penalty(), rate, currency), p.passengerNo(), null, 0))).toList();
        return new RefundQuoteResponse(new RefundQuoteResponse.Quote(answer.providerId(), answer.actionType(),
                answer.refundToken(), money(answer.original(), rate, currency), RefundMoney.of(moneyBack, currency),
                money(answer.penalty(), rate, currency), positive(discount, currency), positive(charge, currency),
                positive(moneyBack.subtract(discount).subtract(charge), currency), passengers, answer.expiresAt()),
                null, "200", true);
    }

    /** Matched by number, else by ticket number; names and types from the booking. */
    private static Optional<PassengerData> passenger(RefundBooking booking, int passengerNo, String ticketNumber,
                                                     RefundMoney original, RefundMoney refund, RefundMoney penalty) {
        Optional<PassengerRow> row = booking.passenger(passengerNo).or(() -> ticketNumber == null ? Optional.empty()
                : booking.tickets().stream().filter(t -> ticketNumber.equals(t.ticketNo())).findFirst()
                .flatMap(t -> booking.passenger(t.passengerNo())));
        return row.map(p -> new PassengerData(ticketNumber != null && !ticketNumber.isBlank() ? ticketNumber
                : booking.ticketNumbers(p.passengerNo()).stream().findFirst().orElse(null), original, refund, penalty,
                p.passengerNo(), Stream.of(p.firstName(), p.lastName()).filter(s -> s != null && !s.isBlank())
                .map(String::trim).collect(Collectors.joining(" ")), p.passengerType()));
    }

    // ---------------------------------------------------------------- refund

    /** @param passengers passenger number and type, in request order */
    public CancelAndRefundResponse refund(int flightId, String bookingRef, String orderId, String refundToken,
                                          List<Integer> passengers, Agent agent) {
        Header header = header(flightId, bookingRef, orderId, agent);
        VoidPassengerChecks.noDuplicates(passengers);
        return lock.withLock(header.bookingRef(), () -> refundLocked(header, refundToken, passengers, agent));
    }

    private CancelAndRefundResponse refundLocked(Header header, String refundToken, List<Integer> passengerNos,
                                                 Agent agent) {
        RefundBooking booking = bookings.load(header);
        checkOrderLock(booking, agent);
        VoidPassengerChecks.inBooking(booking, passengerNos);
        access.notRefundedOrInProgress(booking.bookingRef(), passengerNos, CHECK_FAILED);
        if (!REFUNDABLE.contains(booking.book().bookingStatus())) {
            throw new ConflictException(NOT_REFUNDABLE);
        }
        if (reissued(booking)) {
            throw new ConflictException(REISSUED);
        }
        AfterSalesClient client = client(booking);
        BigDecimal rate = rate(booking);
        SupplierAccount account = access.account(booking);
        ChargeRule rule = bookings.chargeRule(booking, RefundAction.REFUND);
        String transactionId = bookings.transactionId(booking);
        boolean automatic = settings.isActionEnabled(AUTO_REFUND);
        String refundId = ids.request(RefundAction.REFUND);

        log.info("[OnlineRefundService][refundLocked] booking={} passengers={} user={} sent", booking.bookingRef(),
                passengerNos, agent.userId());
        SupplierAnswer answer = client.refund(account, booking, refundToken, agent.correlationId());
        return switch (answer) {
            case SupplierAnswer.Refused refused -> {
                log.warn("[OnlineRefundService][refundLocked] booking={} refused: {}", booking.bookingRef(),
                        refused.message());
                if (refused.message() == null || refused.message().isBlank()) {
                    throw new ConflictException(NOT_COMPLETED);
                }
                throw LegacyApiException.serverError("Refund failed : " + refused.message());
            }
            case SupplierAnswer.Refunded refunded -> {
                RefundRequest request = request(refundId, booking, passengerNos, rule, automatic, agent,
                        refunded.amount().multiply(rate), refunded.penalty().multiply(rate));
                if (!refunded.complete()) {
                    leaveToAdmin(request, REMARK_NO_AMOUNTS);
                    throw new InternalServerException(PENDING_AFTER_CANCEL);
                }
                yield record(booking, passengerNos, request, transactionId, agent);
            }
            case SupplierAnswer.Unknown unknown -> {
                log.error("[OnlineRefundService][refundLocked] booking={} passengers={} SUPPLIER OUTCOME UNKNOWN: {}",
                        booking.bookingRef(), passengerNos, unknown.reason());
                leaveToAdmin(request(refundId, booking, passengerNos, rule, false, agent, BigDecimal.ZERO,
                        BigDecimal.ZERO), VoidTicketService.remark(REMARK_UNKNOWN + unknown.reason()));
                throw new InternalServerException(OUTCOME_UNKNOWN);
            }
            case SupplierAnswer.Voided voided -> throw new IllegalStateException("A refund answered " + voided);
        };
    }

    /** Legacy: the order (or the booking) must be locked, and not by somebody else. */
    private void checkOrderLock(RefundBooking booking, Agent agent) {
        AgentOrderRow order = details.agentOrder(booking.book().orderId()).orElse(null);
        int orderLockedBy = order != null && order.lockedStatus() == LOCKED ? order.lastLockAcquiredBy() : 0;
        ProductRefRow product = details.productRef(booking.bookingRef()).orElse(null);
        int bookingLockedBy = product != null && product.lockedStatus() == LOCKED ? product.lockedReleasedBy() : 0;
        if (orderLockedBy == 0 && bookingLockedBy == 0) {
            throw new ConflictException(LOCK_RELEASED);
        }
        if (orderLockedBy != 0 && orderLockedBy != agent.userId()) {
            throw new ConflictException(LOCK_HELD);
        }
    }

    private boolean reissued(RefundBooking booking) {
        try {
            return actions.isReissueRelated(booking.bookingRef());
        } catch (RuntimeException e) {
            log.error("[OnlineRefundService][reissued] booking={} not checked, refused", booking.bookingRef(), e);
            throw new InternalServerException(CHECK_FAILED);
        }
    }

    private RefundRequest request(String refundId, RefundBooking booking, List<Integer> passengerNos, ChargeRule rule,
                                  boolean automatic, Agent agent, BigDecimal processed, BigDecimal penalty) {
        RefundAmounts amounts = RefundCalculator.ofRefund(booking, passengerNos, rule, processed, penalty);
        return new RefundRequest(refundId, booking.bookingRef(), RefundAction.REFUND, automatic,
                booking.isPartial(passengerNos), automatic ? RefundRequest.INITIATED : RefundRequest.PENDING_APPROVAL,
                amounts, agent.userId(), null);
    }

    // ---------------------------------------------------------------- the supplier has refunded from here on

    private CancelAndRefundResponse record(RefundBooking booking, List<Integer> passengerNos, RefundRequest request,
                                           String transactionId, Agent agent) {
        List<Ticket> tickets = booking.tickets().stream()
                .filter(t -> passengerNos.contains(t.passengerNo()) && !t.cancelled()).toList();
        boolean updated = tickets.isEmpty() || cancelLocally(booking, tickets, agent.userId());
        Set<Integer> cancelled = cancelledPassengers(booking);
        if (!updated || cancelled == null) {
            leaveToAdmin(request, REMARK_LOCAL_FAILURE);
            throw new InternalServerException(PENDING_AFTER_CANCEL);
        }
        RefundRequest toSettle = cancelled.containsAll(passengerNos) ? request
                : new RefundRequest(request.refundId(), request.bookingRef(), request.action(), false,
                request.partial(), RefundRequest.PENDING_APPROVAL, request.amounts(), request.userId(),
                REMARK_PARTLY);
        int status;
        try {
            status = settlement.settle(toSettle, booking, transactionId, agent.name());
        } catch (RefundSettlement.LeftToAdminException e) {
            throw new InternalServerException(PENDING_AFTER_CANCEL);
        } catch (RefundSettlement.NotRecordedException e) {
            throw new InternalServerException(NOT_RECORDED);
        }
        return new CancelAndRefundResponse(RefundMoney.of(request.amounts().refund(), booking.book().currency()),
                status, null, 200, true);
    }

    private boolean cancelLocally(RefundBooking booking, Collection<Ticket> tickets, int userId) {
        try {
            bookings.cancelLocally(booking, tickets, userId);
            return true;
        } catch (RuntimeException e) {
            log.error("[OnlineRefundService][cancelLocally] booking={} refunded at the supplier but not updated",
                    booking.bookingRef(), e);
            return false;
        }
    }

    private Set<Integer> cancelledPassengers(RefundBooking booking) {
        try {
            return Objects.requireNonNull(bookings.cancelledPassengers(booking.book().id()));
        } catch (RuntimeException e) {
            log.error("[OnlineRefundService][cancelledPassengers] booking={} not read after the refund",
                    booking.bookingRef(), e);
            return null;
        }
    }

    private void leaveToAdmin(RefundRequest request, String reason) {
        try {
            settlement.leaveToAdmin(request, reason);
        } catch (RefundSettlement.NotRecordedException e) {
            throw new InternalServerException(NOT_RECORDED);
        }
    }

    // ---------------------------------------------------------------- shared

    /** The booking of the caller's agency; the reference (and order) sent must be the booking's. */
    private Header header(int flightId, String bookingRef, String orderId, Agent agent) {
        Header header = access.header(flightId, agent);
        if (!header.bookingRef().equals(bookingRef) || orderId != null && !header.orderId().equals(orderId)) {
            throw LegacyErrorModelException.unauthorized();
        }
        return header;
    }

    private AfterSalesClient client(RefundBooking booking) {
        return clients.stream().filter(c -> c.refunds(booking.book().supplierName())).findFirst()
                .orElseThrow(() -> new ConflictException(NO_SERVICE));
    }

    /** Supplier currency to booking currency; legacy failed without one. */
    private static BigDecimal rate(RefundBooking booking) {
        BigDecimal rate = booking.money().exchangeRate();
        if (rate == null || rate.signum() <= 0) {
            throw new ConflictException(NO_RATE);
        }
        return rate;
    }

    private static RefundMoney money(BigDecimal supplierAmount, BigDecimal rate, String currency) {
        return supplierAmount == null ? null : RefundMoney.of(supplierAmount.multiply(rate), currency);
    }

    private static RefundMoney positive(BigDecimal amount, String currency) {
        return RefundMoney.of(amount.max(BigDecimal.ZERO), currency);
    }
}
