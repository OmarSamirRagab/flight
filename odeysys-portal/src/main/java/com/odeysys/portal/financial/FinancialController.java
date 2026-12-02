package com.odeysys.portal.financial;

import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.financial.FinancialService.FinancialDetails;
import com.odeysys.portal.financial.FinancialService.PaymentMethod;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Wallet details and payment methods; same paths as legacy {@code FinancialControllerV2}. */
@RestController
@RequestMapping("/v2/financial")
@RequiredArgsConstructor
public class FinancialController {

    private final FinancialService service;

    @GetMapping("/financial-details")
    public FinancialDetails financialDetails(@AuthenticationPrincipal PortalSessionUser user) {
        return service.financialDetails(user);
    }

    @GetMapping("/available-payment-methods")
    public List<PaymentMethod> paymentMethods(@AuthenticationPrincipal PortalSessionUser user,
                                              @RequestParam boolean isTopUp) {
        return service.paymentMethods(user, isTopUp);
    }
}
