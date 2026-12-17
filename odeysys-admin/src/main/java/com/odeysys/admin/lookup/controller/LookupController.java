package com.odeysys.admin.lookup.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.lookup.dto.PaymentModeOption;
import com.odeysys.admin.lookup.dto.UserTypeOption;
import com.odeysys.admin.lookup.service.LookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Drop-downs of the staff and agency forms; same paths and bodies as legacy {@code LookupControllerV2}. */
@RestController
@RequestMapping("/Admin2/lookup")
@RequiredArgsConstructor
public class LookupController {

    private final LookupService lookupService;

    @GetMapping("/userTypeList")
    public List<UserTypeOption> userTypes(@AuthenticationPrincipal AdminSessionUser user) {
        return lookupService.userTypes(user);
    }

    /** The active payment methods. */
    @GetMapping("/paymentModes")
    public List<PaymentModeOption> paymentModes() {
        return lookupService.paymentModes();
    }

    @GetMapping("/userRoles")
    public List<IdName> userRoles() {
        return lookupService.userRoles();
    }
}
