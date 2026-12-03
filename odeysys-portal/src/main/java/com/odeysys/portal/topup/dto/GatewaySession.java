package com.odeysys.portal.topup.dto;

/** Legacy {@code BankMisrTopUpResponse}. */
public record GatewaySession(String merchant, String transactionId, String sessionId, String amount, String orderId,
                             String returnUrl, String currency, String checkoutScriptUrl) {
}
