package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.NdcAfterSalesClient;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.RefundMoney;
import com.odeysys.common.bookingdetails.dto.VoidTicketResponse;
import com.odeysys.common.bookingdetails.dto.VoidTicketResponse.Payload;
import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.repository.RefundBookingRepository.Header;
import com.odeysys.common.bookingdetails.repository.RefundRequestRepository;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@code POST void-request}: voids at the supplier, then records the void with the refund requests and credits the
 * wallet with what was paid minus discount and void charge, now ({@code AGENCY_AUTO_VOID_ENABLED}) or once an admin
 * approves. Port of legacy {@code VoidTicketServiceImpl}. Everything that can fail is read before the supplier is
 * called; after it, every failure leaves a request an admin can see.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoidTicketService {

    static final String AUTO_VOID = "AGENCY_AUTO_VOID_ENABLED";

    static final String CREDITED = "The tickets were voided and the wallet was credited.";
    static final String PENDING = "The tickets were voided. The wallet credit is pending admin approval.";
    static final String CREDIT_FAILED = "The tickets were voided at the supplier, but the wallet credit could not be "
            + "completed. It is recorded for admin review.";
    static final String NOT_RECORDED = "The tickets were voided at the supplier, but the void could not be recorded. "
            + "Please contact support.";
    static final String NOT_AVAILABLE = "Void is not available for this booking.";
    static final String SUPPLIER_NOT_SUPPORTED =
            "Online void is not available for this supplier yet. Please contact support.";
    static final String NOT_COMPLETED =
            "The supplier did not void the selected tickets. Nothing was charged or credited.";
    static final String CHECK_FAILED = "The void could not be checked. Please try again later.";
    static final String VOID_IN_PROGRESS = "A void of passenger(s) %s is already in progress or pending admin approval. "
            + "Please deselect them and try again.";
    static final String OUTCOME_UNKNOWN = "The void result from the supplier is unknown. Please check the tickets with "
            + "the supplier before trying again.";

    static final String REMARK_UNKNOWN =
            "SUPPLIER RESULT UNKNOWN: check that the tickets are voided before approving. ";
    static final String REMARK_LOCAL_FAILURE = "Voided at the supplier, but the booking was not updated.";
    static final String REMARK_PARTLY = "Check the amount: not every ticket of these passengers was voided.";
    private static final int MANUAL = 2;

    private final RefundLock lock;
    private final RefundAccess access;
    private final RefundBookingService bookings;
    private final RefundRequestRepository requestRows;
    private final RefundRequestService requests;
    private final RefundSettlement settlement;
    private final RefundIds ids;
    private final VoidEligibilityService eligibility;
    private final NdcAfterSalesClient supplier;
    private final SystemSettingService settings;

    public VoidTicketResponse voidTickets(int flightId, List<Integer> passengerNos, Agent agent) {
        Header header = access.header(flightId, agent);
        VoidPassengerChecks.noDuplicates(passengerNos);
        return lock.withLock(header.bookingRef(), () -> voidLocked(header, passengerNos, agent));
    }

    private VoidTicketResponse voidLocked(Header header, List<Integer> passengerNos, Agent agent) {
        RefundBooking booking = bookings.load(header);
        check(booking, passengerNos);

        SupplierAccount account = access.account(booking);
        ChargeRule rule = bookings.chargeRule(booking, RefundAction.VOID);
        String transactionId = bookings.transactionId(booking);
        boolean automatic = settings.isActionEnabled(AUTO_VOID);
        RefundRequest selected = request(booking, passengerNos, rule, automatic, agent);

        log.info("[VoidTicketService][voidLocked] booking={} passengers={} user={} sent", booking.bookingRef(),
                passengerNos, agent.userId());
        SupplierAnswer answer = supplier.voidTickets(account, booking, passengerNos, agent.correlationId());
        return switch (answer) {
            case SupplierAnswer.Refused refused -> throw refused(booking, refused);
            case SupplierAnswer.Voided voided -> {
                List<Ticket> tickets = voidedTickets(booking, passengerNos, voided.ticketNumbers());
                if (tickets.isEmpty()) {
                    throw unknown(selected, "Other tickets were voided: " + voided.ticketNumbers());
                }
                yield record(booking, tickets, selected, rule, automatic, transactionId, agent);
            }
            case SupplierAnswer.Unknown unknown -> throw unknown(selected, unknown.reason());
            case SupplierAnswer.Refunded refunded -> throw unknown(selected, "Answered as a refund: " + refunded);
        };
    }

    private void check(RefundBooking booking, List<Integer> passengerNos) {
        VoidPassengerChecks.inBooking(booking, passengerNos);
        List<Integer> inProgress;
        try {
            inProgress = requestRows.passengersWithVoidInProgress(booking.bookingRef(), passengerNos);
        } catch (RuntimeException e) {
            // Unknown state: refused rather than voided and charged twice.
            log.error("[VoidTicketService][check] booking={} not checked, refused", booking.bookingRef(), e);
            throw new InternalServerException(CHECK_FAILED);
        }
        if (!inProgress.isEmpty()) {
            throw new ValidationException(String.format(VOID_IN_PROGRESS, inProgress));
        }
        // Legacy cancelled a manual booking on our side only, and credited it.
        if (booking.book().bookingType() == MANUAL || !eligibility.isAllowed(new BookingRows(booking.book(),
                booking.segments(), booking.legs(), List.of(), booking.invoices()))) {
            throw new ConflictException(NOT_AVAILABLE);
        }
        String supplierName = booking.book().supplierName();
        if (!SupplierAfterSales.ticketVoid(supplierName) || !supplier.voids(supplierName)) {
            throw new ConflictException(SUPPLIER_NOT_SUPPORTED);
        }
        access.notRefundedOrInProgress(booking.bookingRef(), passengerNos, CHECK_FAILED);
        VoidPassengerChecks.voidable(booking, passengerNos);
        VoidPassengerChecks.allSelected(booking, passengerNos);
    }

    private RefundRequest request(RefundBooking booking, List<Integer> passengerNos, ChargeRule rule,
                                  boolean automatic, Agent agent) {
        RefundAmounts amounts = RefundCalculator.ofVoid(booking, passengerNos, rule);
        return new RefundRequest(ids.request(RefundAction.VOID), booking.bookingRef(), RefundAction.VOID, automatic,
                booking.isPartial(passengerNos), automatic ? RefundRequest.INITIATED : RefundRequest.PENDING_APPROVAL,
                amounts, agent.userId(), null);
    }

    private static ConflictException refused(RefundBooking booking, SupplierAnswer.Refused refused) {
        log.warn("[VoidTicketService][voidLocked] booking={} refused by the supplier: {}", booking.bookingRef(),
                refused.message());
        return new ConflictException(refused.message() == null || refused.message().isBlank() ? NOT_COMPLETED
                : refused.message());
    }

    /** Recorded for an admin and not sent again: the request also blocks a second void of the passengers. */
    private InternalServerException unknown(RefundRequest selected, String reason) {
        log.error("[VoidTicketService][unknown] booking={} passengers={} SUPPLIER OUTCOME UNKNOWN: {}",
                selected.bookingRef(), selected.passengerNos(), reason);
        leaveToAdmin(selected, remark(REMARK_UNKNOWN + reason));
        return new InternalServerException(OUTCOME_UNKNOWN);
    }

    /** The column holds 500 characters. */
    static String remark(String text) {
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    private void leaveToAdmin(RefundRequest request, String reason) {
        try {
            settlement.leaveToAdmin(request, reason);
        } catch (RefundSettlement.NotRecordedException e) {
            throw new InternalServerException(NOT_RECORDED);
        }
    }

    /** The selected tickets among those the supplier names; it may add an airline prefix to the number. */
    private static List<Ticket> voidedTickets(RefundBooking booking, List<Integer> passengerNos,
                                              List<String> voidedNumbers) {
        List<String> voided = voidedNumbers.stream().map(VoidTicketService::plain).toList();
        return booking.tickets().stream().filter(t -> passengerNos.contains(t.passengerNo()) && t.hasNumber()
                && voided.stream().anyMatch(number -> number.contains(plain(t.ticketNo())))).toList();
    }

    private static String plain(String ticketNumber) {
        return ticketNumber.replaceAll("[\\s-]", "");
    }

    // ---------------------------------------------------------------- the supplier has voided from here on

    private VoidTicketResponse record(RefundBooking booking, List<Ticket> tickets, RefundRequest selected,
                                      ChargeRule rule, boolean automatic, String transactionId, Agent agent) {
        List<Integer> voided = selected.passengerNos().stream()
                .filter(no -> tickets.stream().anyMatch(t -> t.passengerNo() == no)).toList();
        RefundRequest request = voided.equals(selected.passengerNos()) ? selected
                : request(booking, voided, rule, automatic, agent);
        boolean updated = cancelLocally(booking, tickets, agent.userId());
        Set<Integer> cancelled = cancelledPassengers(booking);
        setVoidFlag(booking.bookingRef());

        int status;
        if (!updated || cancelled == null) {
            leaveToAdmin(request, REMARK_LOCAL_FAILURE);
            status = RefundRequest.SYSTEM_FAILED;
        } else {
            requests.auditVoid(agent.name(), agent.userId(), booking.bookingRef(), voided);
            status = settle(cancelled.containsAll(voided) ? request : underReview(request), booking, transactionId,
                    agent);
        }
        String currency = booking.book().currency();
        return new VoidTicketResponse(200, message(status), new Payload(status,
                RefundMoney.of(request.amounts().charge(), currency),
                RefundMoney.of(request.amounts().refund(), currency)));
    }

    private int settle(RefundRequest request, RefundBooking booking, String transactionId, Agent agent) {
        try {
            return settlement.settle(request, booking, transactionId, agent.name());
        } catch (RefundSettlement.LeftToAdminException e) {
            throw new InternalServerException(CREDIT_FAILED);
        } catch (RefundSettlement.NotRecordedException e) {
            throw new InternalServerException(NOT_RECORDED);
        }
    }

    private static RefundRequest underReview(RefundRequest request) {
        return new RefundRequest(request.refundId(), request.bookingRef(), request.action(), false, request.partial(),
                RefundRequest.PENDING_APPROVAL, request.amounts(), request.userId(), REMARK_PARTLY);
    }

    private boolean cancelLocally(RefundBooking booking, List<Ticket> tickets, int userId) {
        try {
            bookings.cancelLocally(booking, tickets, userId);
            return true;
        } catch (RuntimeException e) {
            log.error("[VoidTicketService][cancelLocally] booking={} voided at the supplier but not updated",
                    booking.bookingRef(), e);
            return false;
        }
    }

    /** Read again after the void; null when that fails. */
    private Set<Integer> cancelledPassengers(RefundBooking booking) {
        try {
            return Objects.requireNonNull(bookings.cancelledPassengers(booking.book().id()));
        } catch (RuntimeException e) {
            log.error("[VoidTicketService][cancelledPassengers] booking={} not read after the void",
                    booking.bookingRef(), e);
            return null;
        }
    }

    private void setVoidFlag(String bookingRef) {
        try {
            bookings.setVoidFlag(bookingRef);
        } catch (RuntimeException e) {
            log.error("[VoidTicketService][setVoidFlag] booking={} will stay cancelled once credited", bookingRef, e);
        }
    }

    private static String message(int status) {
        return switch (status) {
            case RefundRequest.REFUNDED -> CREDITED;
            case RefundRequest.SYSTEM_FAILED -> CREDIT_FAILED;
            default -> PENDING;
        };
    }
}
