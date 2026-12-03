package com.odeysys.portal.booking.controller;

import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookingRow;
import com.odeysys.portal.booking.dto.SearchRequest;
import com.odeysys.portal.booking.dto.StatusOption;
import com.odeysys.portal.booking.service.BookingSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** My bookings; same paths as legacy {@code SearchBookingController}. */
@RestController
@RequiredArgsConstructor
public class BookingSearchController {

    private final BookingSearchService service;

    @GetMapping("/v2/booking-status")
    public List<StatusOption> bookingStatuses() {
        return service.statuses("BOOKING_STATUS");
    }

    @GetMapping("/v2/agency-booking-status")
    public List<StatusOption> agencyBookingStatuses() {
        return service.statuses("AGENT_BOOKING_STATUS");
    }

    /** {@code page}/{@code size} 0 = everything, like legacy. */
    @PostMapping("/v2/search-booking")
    public PaginatedResponse<BookingRow> search(@AuthenticationPrincipal PortalSessionUser user,
                                                @RequestParam int page, @RequestParam int size,
                                                @RequestBody SearchRequest request) {
        return service.search(user, request, page, size);
    }
}
