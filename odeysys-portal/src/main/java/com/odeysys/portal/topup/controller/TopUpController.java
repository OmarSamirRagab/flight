package com.odeysys.portal.topup.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.topup.dto.PaymentType;
import com.odeysys.portal.topup.dto.TopUpDetails;
import com.odeysys.portal.topup.service.TopUpBalanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Wallet top-up; same paths as legacy {@code TopUpV2Controller}. This class holds the endpoints that do not move
 * money; the payment flows are in {@link TopUpPaymentController}.
 */
@RestController
@RequestMapping("/v2/topUp")
@RequiredArgsConstructor
public class TopUpController {

    private final TopUpBalanceService balanceService;

    /** Empty body when the agency has no financial record, like legacy. */
    @GetMapping
    public ResponseEntity<TopUpDetails> details(@AuthenticationPrincipal PortalSessionUser user) {
        TopUpDetails details = balanceService.details(user);
        return details == null ? ResponseEntity.ok().build() : ResponseEntity.ok(details);
    }

    @GetMapping("/payment-methods")
    public List<PaymentType> paymentTypes() {
        return balanceService.paymentTypes();
    }
}
