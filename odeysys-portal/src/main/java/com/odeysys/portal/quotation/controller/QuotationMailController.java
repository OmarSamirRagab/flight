package com.odeysys.portal.quotation.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.quotation.dto.MessageResponse;
import com.odeysys.portal.quotation.dto.SendQuoteRequest;
import com.odeysys.portal.quotation.service.QuotationMailService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /v2/quotation/send-quotation-mail} (legacy {@code QuotationControllerV2}). It sends mail, so it exists
 * only with {@code odeysys.portal.quotation-mail.enabled=true} (404 otherwise).
 */
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.quotation-mail.enabled", havingValue = "true")
public class QuotationMailController {

    private final QuotationMailService service;

    @PostMapping("/v2/quotation/send-quotation-mail")
    public MessageResponse send(@AuthenticationPrincipal PortalSessionUser user,
                                @RequestBody(required = false) SendQuoteRequest request) {
        return service.send(user, request);
    }
}
