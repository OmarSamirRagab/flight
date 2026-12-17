package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.bookingdetails.service.DocumentMailService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The document mails of legacy {@code BookingDetailsControllerV2}; they send e-mail, so they have their own switch. */
@RestController
@RequestMapping("/v2/bookingDetails2")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.document-mail.enabled", havingValue = "true")
public class DocumentMailController {

    private final DocumentMailService service;

    @PostMapping("/sendMailWithDocument")
    public ActionResponse documents(@AuthenticationPrincipal PortalSessionUser user,
                                    @RequestBody DocumentMailService.DocumentMail request) {
        return service.sendDocuments(user, request);
    }

    @PostMapping("/sendMailWithDocumentVoucher")
    public ActionResponse voucher(@AuthenticationPrincipal PortalSessionUser user,
                                  @RequestBody DocumentMailService.VoucherMail request) {
        return service.sendVoucher(user, request);
    }

    @PostMapping("/sendMailWithFinancialDocument")
    public ActionResponse financialDocuments(@AuthenticationPrincipal PortalSessionUser user,
                                             @RequestBody DocumentMailService.DocumentMail request) {
        return service.sendFinancialDocuments(user, request);
    }
}
