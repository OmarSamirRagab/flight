package com.odeysys.portal.transferpnr.controller;

import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.booking.service.TransferPnrPortalService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.transferpnr.dto.CheckAgencyRequest;
import com.odeysys.portal.transferpnr.dto.PnrAgencyDetailsResponse;
import com.odeysys.portal.transferpnr.dto.PnrRequest;
import com.odeysys.portal.transferpnr.dto.TransferPnrViewResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Transfer PNR endpoints that change nothing; legacy {@code TransferPnrControllerV2}. */
@RestController
@RequestMapping("/v2/transfer-pnr")
@RequiredArgsConstructor
public class TransferPnrController {

    private final TransferPnrService service;
    private final TransferPnrPortalService portalService;

    @PostMapping("/get-pnr-agency-details")
    public PnrAgencyDetailsResponse pnrAgencyDetails(@AuthenticationPrincipal PortalSessionUser user,
                                                     @Valid @RequestBody PnrRequest request) {
        return new PnrAgencyDetailsResponse(service.pnrAgency(caller(user), request.pnr()));
    }

    @PostMapping("/check-target-agency")
    public ResponseEntity<Void> checkTargetAgency(@AuthenticationPrincipal PortalSessionUser user,
                                                  @RequestBody CheckAgencyRequest request) {
        service.checkTargetAgency(caller(user), request.targetAgencyCode());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/get-pnr-transfer-request")
    public TransferPnrViewResponse pnrTransferRequest(@AuthenticationPrincipal PortalSessionUser user,
                                                      @Valid @RequestBody PnrRequest request) {
        return portalService.view(user, caller(user), request.pnr());
    }

    static TransferPnrService.Caller caller(PortalSessionUser user) {
        return user == null ? null : new TransferPnrService.Caller(user.getUserId(), user.getUserType(),
                user.getAgencyCode(), user.getBranchCode(), user.isTransferPnr());
    }
}
