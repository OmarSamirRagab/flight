package com.odeysys.portal.topup;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.topup.TopUpBalanceService.TopUpDetails;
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

    /** Legacy {@code PaymentTypeDto}. */
    @JsonPropertyOrder({"code", "type"})
    public record PaymentType(int code, String type) {
    }

    /** How a cash top-up was paid (legacy {@code com.tt.nc.enums.PaymentType} without OnFlyMarkup_Refund). */
    static final List<PaymentType> PAYMENT_TYPES = List.of(
            new PaymentType(0, "bankTransfer"),
            new PaymentType(1, "bankDeposit"),
            new PaymentType(2, "cashDeposit"),
            new PaymentType(3, "Discount"),
            new PaymentType(4, "Refund"),
            new PaymentType(5, "Compensation"),
            new PaymentType(6, "qRCodeDeposit"));

    /** Empty body when the agency has no financial record, like legacy. */
    @GetMapping
    public ResponseEntity<TopUpDetails> details(@AuthenticationPrincipal PortalSessionUser user) {
        TopUpDetails details = balanceService.details(user);
        return details == null ? ResponseEntity.ok().build() : ResponseEntity.ok(details);
    }

    @GetMapping("/payment-methods")
    public List<PaymentType> paymentTypes() {
        return PAYMENT_TYPES;
    }
}
