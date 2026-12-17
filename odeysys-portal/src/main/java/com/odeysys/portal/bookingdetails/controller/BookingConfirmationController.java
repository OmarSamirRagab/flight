package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse;
import com.odeysys.common.bookingdetails.service.BookingConfirmationService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Legacy {@code ETicketViewerController} and {@code BookingConfirmController}. */
@RestController
@RequiredArgsConstructor
public class BookingConfirmationController {

    private final BookingConfirmationService service;

    @GetMapping("/v2/viewETicket/{orderId:.+}")
    public BookingConfirmationResponse eTicket(@AuthenticationPrincipal PortalSessionUser user,
                                               @PathVariable String orderId) {
        return service.load(orderId, viewer(user), true);
    }

    @GetMapping("/v2/bookingConfirm/{orderId:.+}")
    public BookingConfirmationResponse confirmation(@AuthenticationPrincipal PortalSessionUser user,
                                                    @PathVariable String orderId) {
        return service.load(orderId, viewer(user), false);
    }

    private static BookingConfirmationService.Viewer viewer(PortalSessionUser user) {
        return new BookingConfirmationService.Viewer(user.getAgencyCode(), user.getAgencyName(), user.getAgentId(),
                user.getBranchId(), user.getCountryId(), user.getEmail(), user.getPhoneNumber(),
                user.getActualDecimalCount(), user.getRoundUpStatus());
    }
}
