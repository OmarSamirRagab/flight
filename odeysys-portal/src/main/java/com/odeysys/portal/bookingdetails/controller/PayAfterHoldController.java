package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldFareConfirmResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldRequest;
import com.odeysys.portal.booking.service.PayAfterHoldPortalService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pay after hold; same paths as legacy {@code BookingDetailsControllerV2.fareConfirmForPayAfterHold} and
 * {@code payAfterHold}. They charge money and issue tickets: registered only with
 * {@code odeysys.portal.pay-after-hold.enabled=true}.
 */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.pay-after-hold.enabled", havingValue = "true")
public class PayAfterHoldController {

    private final PayAfterHoldPortalService service;

    @PostMapping("/fare-confirm-for-pay-after-hold")
    public PayAfterHoldFareConfirmResponse fareConfirm(@AuthenticationPrincipal PortalSessionUser user,
                                                       @RequestBody(required = false) PayAfterHoldRequest request) {
        return service.fareConfirm(user, request);
    }

    @PostMapping("/pay-after-hold")
    public BookAndPayResponse pay(@AuthenticationPrincipal PortalSessionUser user,
                                  @RequestHeader(value = "FlightToken",
                                          required = false) String flightToken,
                                  @RequestBody(required = false) PayAfterHoldRequest request, HttpSession session) {
        return service.pay(user, flightToken, request, session.getId());
    }
}
