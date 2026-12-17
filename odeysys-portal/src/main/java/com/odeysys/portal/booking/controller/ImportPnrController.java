package com.odeysys.portal.booking.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.booking.dto.ImportPnrResponse;
import com.odeysys.portal.booking.dto.PayImportPnrRequest;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.booking.service.ImportPnrPortalService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Import PNR; same paths as legacy {@code BookingControllerV2.searchPnr}, {@code importPNRPricingAfterPayClick} and
 * {@code payImport}; registered only with
 * {@code odeysys.portal.import-pnr.enabled=true}.
 */
@RestController
@RequestMapping("/v2/booking")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.import-pnr.enabled", havingValue = "true")
public class ImportPnrController {

    private final ImportPnrPortalService service;

    @PostMapping("/search-pnr")
    public ImportPnrResponse searchPnr(@AuthenticationPrincipal PortalSessionUser user,
                                       @RequestBody(required = false) SearchPnrRequest request) {
        return service.search(user, request);
    }

    @PostMapping("/import-pnr-pricing")
    public FareConfirmationResponse pricing(@AuthenticationPrincipal PortalSessionUser user,
                                            @RequestHeader(value = "token", required = false) String token,
                                            @RequestParam(required = false) Integer ticketingType) {
        return service.pricing(user, token, ticketingType);
    }

    @PostMapping("/pay-import-pnr")
    public BookAndPayResponse pay(@AuthenticationPrincipal PortalSessionUser user,
                                  @RequestHeader(value = "FlightToken", required = false) String token,
                                  @RequestBody(required = false) PayImportPnrRequest request, HttpSession session) {
        return service.pay(user, token, request, session.getId());
    }
}
