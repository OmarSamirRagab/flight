package com.odeysys.admin.booking.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.booking.dto.BookingSearchRequest;
import com.odeysys.admin.booking.dto.BookingSearchRow;
import com.odeysys.admin.booking.service.BookingSearchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.common.bookingdetails.service.OrderLockService.LockResponse;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The search booking page; same paths and bodies as legacy admin {@code BookingSearchControllerV2} and the lock of
 * {@code BookingDetailsControllerV2}.
 */
@RestController
@RequiredArgsConstructor
public class BookingSearchController {

    private final BookingSearchService bookings;

    /** @param bookingRefId one booking of the order; null for the whole order */
    public record LockRequest(String bookingRefId, String orderId) {
    }

    @PostMapping("/Booking2/search")
    public PaginatedResponse<BookingSearchRow> search(@AuthenticationPrincipal AdminSessionUser user,
                                                      @RequestBody @Valid BookingSearchRequest request,
                                                      @RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size) {
        return bookings.search(user, request, page, size);
    }

    @GetMapping("/Booking2/payment-statuses")
    public List<IdName> paymentStatuses() {
        return bookings.paymentStatuses();
    }

    @GetMapping("/Booking2/booking-statuses")
    public List<IdName> bookingStatuses() {
        return bookings.bookingStatuses();
    }

    @PatchMapping("/v2/bookingDetails2/lockUnLock")
    public LockResponse lockUnlock(@AuthenticationPrincipal AdminSessionUser user, @RequestBody LockRequest request) {
        return bookings.lockUnlock(user, request.orderId(), request.bookingRefId());
    }
}
