package com.odeysys.portal.transferpnr.controller;

import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.auth.dto.MessageResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.common.flight.repository.PayAfterHoldQuoteStore;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.service.TransferPnrPortalService;
import com.odeysys.portal.transferpnr.dto.PayTransferRequest;
import com.odeysys.portal.transferpnr.dto.SendTransferRequest;
import jakarta.servlet.http.HttpSession;
import com.odeysys.portal.transferpnr.dto.UpdateStatusRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Transfer PNR endpoints that change a booking or charge money (legacy {@code TransferPnrControllerV2}); registered only
 * with {@code odeysys.portal.transfer-pnr.enabled=true}.
 */
@Slf4j
@RestController
@RequestMapping("/v2/transfer-pnr")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.transfer-pnr.enabled", havingValue = "true")
public class TransferPnrActionController {

    private final TransferPnrService service;
    private final PayAfterHoldQuoteStore quotes;
    private final TransferPnrPortalService portalService;

    @PostMapping("/send")
    public MessageResponse send(@AuthenticationPrincipal PortalSessionUser user,
                                @Valid @RequestBody SendTransferRequest request) {
        return new MessageResponse(service.send(TransferPnrController.caller(user), request.pnr(),
                request.fromAgency(), request.toAgency()));
    }

    @PatchMapping("/update-request-status")
    public MessageResponse updateRequestStatus(@AuthenticationPrincipal PortalSessionUser user,
                                               @RequestHeader(value = "FlightToken", required = false) String token,
                                               @Valid @RequestBody UpdateStatusRequest request) {
        String message = service.updateStatus(TransferPnrController.caller(user), request.pnr(),
                request.status() == null ? null : request.status().ordinal());
        // Legacy cleared the flight token of the request it showed; the price can no longer be paid.
        try {
            quotes.use(token, user.getAgencyCode(), user.getUserId());
        } catch (RuntimeException e) {
            log.warn("[TransferPnrActionController][updateRequestStatus] token not cleared, it expires on its own", e);
        }
        return new MessageResponse(message);
    }

    @PostMapping("/process-make-transfer-pnr")
    public BookAndPayResponse processMakeTransferPnr(@AuthenticationPrincipal PortalSessionUser user,
                                                     @RequestHeader(value = "FlightToken", required = false)
                                                     String token,
                                                     @RequestBody(required = false) PayTransferRequest request,
                                                     HttpSession session) {
        return portalService.pay(user, TransferPnrController.caller(user), token, request, session.getId());
    }
}
