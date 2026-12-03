package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.booking.service.FareConfirmationPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fare confirmation; same paths as legacy {@code com.tt.odeysysportal.v2.booking.controller.BookingControllerV2}. */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class FareConfirmationController {

    static final String FLIGHT_TOKEN_HEADER = "FlightToken";

    private final FareConfirmationPortalService service;

    @PostMapping("/fare-confirmation")
    public FareConfirmationResponse fareConfirmation(@AuthenticationPrincipal PortalSessionUser user,
                                                     @RequestBody(required = false) FareConfirmationRequest request) {
        return service.confirm(user, request);
    }

    /** Releases a confirmed flight the agent leaves (legacy {@code removeCachedOffer}): always 204. */
    @DeleteMapping("/offer")
    public ResponseEntity<Void> removeOffer(@AuthenticationPrincipal PortalSessionUser user,
                                            @RequestHeader(value = FLIGHT_TOKEN_HEADER, required = false)
                                            String flightToken) {
        service.release(user, flightToken);
        return ResponseEntity.noContent().build();
    }
}
