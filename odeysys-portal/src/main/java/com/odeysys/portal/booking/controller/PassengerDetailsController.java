package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.AddPaxRequest;
import com.odeysys.portal.booking.dto.AddPaxResponse;
import com.odeysys.portal.booking.dto.FareRuleCheckResponse;
import com.odeysys.portal.booking.dto.PaxDetailsResponse;
import com.odeysys.portal.booking.service.AddPaxPortalService;
import com.odeysys.portal.booking.service.PassengerDetailsPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Passenger page of a confirmed flight; same paths as legacy {@code BookingControllerV2}. The flight comes from the
 * header {@code FlightToken} (HTTP headers are case-insensitive, so legacy's {@code flightToken} header is the same).
 */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class PassengerDetailsController {

    private final PassengerDetailsPortalService service;
    private final AddPaxPortalService addPaxService;

    @GetMapping("/pax-details")
    public PaxDetailsResponse paxDetails(@AuthenticationPrincipal PortalSessionUser user,
                                         @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                 required = false) String flightToken) {
        return service.paxDetails(user, flightToken);
    }

    @GetMapping("/fare-rule-check-pax")
    public FareRuleCheckResponse fareRuleCheckPax(@AuthenticationPrincipal PortalSessionUser user,
                                                  @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                                          required = false) String flightToken) {
        return service.fareRules(user, flightToken);
    }

    @PostMapping("/add-pax")
    public AddPaxResponse addPax(@AuthenticationPrincipal PortalSessionUser user,
                                 @RequestHeader(value = FareConfirmationController.FLIGHT_TOKEN_HEADER,
                                         required = false) String flightToken,
                                 @RequestBody(required = false) AddPaxRequest request) {
        return addPaxService.addPax(user, flightToken, request);
    }
}
