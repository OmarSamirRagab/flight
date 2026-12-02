package com.odeysys.portal.topup;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.topup.TopUpPaymentService.CardRequest;
import com.odeysys.portal.topup.TopUpPaymentService.CashRequest;
import com.odeysys.portal.topup.TopUpPaymentService.FawryCallback;
import com.odeysys.portal.topup.TopUpPaymentService.FawryRequest;
import com.odeysys.portal.topup.TopUpPaymentService.FawryResult;
import com.odeysys.portal.topup.TopUpPaymentService.GatewaySession;
import com.odeysys.portal.topup.TopUpPaymentService.PaymentResult;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Money-moving top-up endpoints; same paths and bodies as legacy {@code TopUpV2Controller} and the Fawry callback of
 * {@code OnlinePaymentCallBackController}. Outcomes per gateway as legacy: Banque Misr answers an empty result when
 * the payment is not completed, Credit Agricole answers 400.
 */
@RestController
@RequiredArgsConstructor
public class TopUpPaymentController {

    private final TopUpPaymentService service;

    @PostMapping("/v2/topUp/payment-topUp-cash")
    public PaymentResult cash(@AuthenticationPrincipal PortalSessionUser user, @RequestBody CashRequest request,
                              HttpServletRequest http) {
        return service.cash(user, request, http.getSession().getId());
    }

    @PostMapping("/v2/topUp/bank-misr-request")
    public GatewaySession banqueMisrRequest(@AuthenticationPrincipal PortalSessionUser user,
                                            @RequestBody CardRequest request, HttpServletRequest http) {
        return service.startCard(user, TopUpPaymentService.BANQUE_MISR, request, http.getSession().getId());
    }

    @PostMapping("/v2/topUp/credit-agricole-request")
    public GatewaySession creditAgricoleRequest(@AuthenticationPrincipal PortalSessionUser user,
                                                @RequestBody CardRequest request, HttpServletRequest http) {
        return service.startCard(user, TopUpPaymentService.CREDIT_AGRICOLE, request, http.getSession().getId());
    }

    @GetMapping("/v2/topUp/bank-misr-response")
    public PaymentResult banqueMisrResponse(@AuthenticationPrincipal PortalSessionUser user, @RequestParam String txnref,
                                            @RequestParam(required = false) String resultIndicator) {
        PaymentResult result = service.finishCard(user, TopUpPaymentService.BANQUE_MISR, txnref, resultIndicator);
        return result == null ? PaymentResult.empty() : result;
    }

    @GetMapping("/v2/topUp/credit-agricole-response")
    public ResponseEntity<?> creditAgricoleResponse(@AuthenticationPrincipal PortalSessionUser user,
                                                    @RequestParam String txnref,
                                                    @RequestParam(required = false) String resultIndicator) {
        PaymentResult result = service.finishCard(user, TopUpPaymentService.CREDIT_AGRICOLE, txnref, resultIndicator);
        if (result == null || !"Success".equals(result.status())) {
            return ResponseEntity.badRequest().body(Map.of("message", TopUpPaymentService.NOT_COMPLETED));
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/v2/topUp/payment-topUp-fawry")
    public FawryResult fawry(@AuthenticationPrincipal PortalSessionUser user, @RequestBody FawryRequest request,
                             HttpServletRequest http) {
        return service.startFawry(user, request, http.getSession().getId());
    }

    /** Fawry's payment notification (public; verified against Fawry's status API). */
    @PostMapping("/update-fawry-payment-status")
    public void fawryCallback(@RequestBody FawryCallback callback) {
        service.fawryCallback(callback);
    }

    /** Legacy {@code OnlinePaymentException}: 400 {@code {"statusCode":400,"message":...}}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FawryError(int statusCode, String message) {
    }

    @ExceptionHandler(TopUpPaymentService.FawryException.class)
    public ResponseEntity<FawryError> fawryFailed(TopUpPaymentService.FawryException e) {
        return ResponseEntity.badRequest().body(new FawryError(400, e.getMessage()));
    }
}
