package com.odeysys.portal.transferpnr.controller;

import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.auth.dto.MessageResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.transferpnr.dto.SendTransferRequest;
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
@RestController
@RequestMapping("/v2/transfer-pnr")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.transfer-pnr.enabled", havingValue = "true")
public class TransferPnrActionController {

    private final TransferPnrService service;

    @PostMapping("/send")
    public MessageResponse send(@AuthenticationPrincipal PortalSessionUser user,
                                @Valid @RequestBody SendTransferRequest request) {
        return new MessageResponse(service.send(TransferPnrController.caller(user), request.pnr(),
                request.fromAgency(), request.toAgency()));
    }
}
