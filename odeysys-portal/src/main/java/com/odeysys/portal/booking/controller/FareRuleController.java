package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.booking.dto.FareRuleCheckResponse;
import com.odeysys.portal.booking.dto.LccFareRule;
import com.odeysys.portal.booking.service.FareRulePortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Fare rules of a search result or of a flight token; same paths as legacy {@code BookingControllerV2}. */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
public class FareRuleController {

    private final FareRulePortalService service;

    /** Legacy read the flight token from the header {@code token} here, not {@code FlightToken}. */
    @GetMapping("/fare-rule-check")
    public FareRuleCheckResponse fareRuleCheck(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestHeader(value = "token", required = false) String token) {
        return service.fareRules(user, token);
    }

    @PostMapping("/fare-rule-check-search")
    public FareRuleCheckResponse fareRuleCheckSearch(@AuthenticationPrincipal PortalSessionUser user,
                                                     @RequestBody(required = false) FareConfirmationRequest request) {
        return service.searchFareRules(user, request);
    }

    @PostMapping("/LCC-fare-rule")
    public List<LccFareRule> lccFareRule(@AuthenticationPrincipal PortalSessionUser user,
                                         @RequestBody(required = false) FareConfirmationRequest request) {
        return service.lccFareRules(user, request);
    }
}
