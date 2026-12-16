package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse;
import com.odeysys.common.bookingdetails.service.BookingDetailsService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Booking-details page; same path as legacy {@code BookingDetailsControllerV2.getBookingDetailsInfo}. Registered only
 * with {@code odeysys.portal.booking-details.enabled=true} until the whole response is ported (see
 * {@link BookingDetailsService}).
 */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.booking-details.enabled", havingValue = "true")
public class BookingDetailsController {

    private final BookingDetailsService service;

    @GetMapping("/itinerary/{orderId:.+}")
    public BookingDetailsResponse itinerary(@AuthenticationPrincipal PortalSessionUser user,
                                            @PathVariable String orderId) {
        return service.load(orderId, new BookingDetailsService.Viewer(user.getUserId(), user.getAgencyCode()));
    }
}
