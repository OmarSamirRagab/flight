package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** The bank page to open: one of the two is set (legacy {@code PaymentMethodResponse}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"bankMisrResponse", "bankGatewayResponse"})
public record PaymentMethodResponse(BankMisr bankMisrResponse, BankGateway bankGatewayResponse) {

    /** Banque Misr lightbox session (legacy {@code BankMisrResponse}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"merchantName", "sessionId", "orderId", "transactionId", "currency", "paymentAmount"})
    public record BankMisr(String merchantName, String sessionId, String orderId, String transactionId,
                           String currency, String paymentAmount) {
    }

    /** Credit Agricole hosted page session (legacy {@code BankGatewayResponse}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"paymentMode", "pgName", "merchant", "sessionId", "orderId", "transactionId", "currency",
            "amount", "checkoutScriptUrl"})
    public record BankGateway(int paymentMode, String pgName, String merchant, String sessionId, String orderId,
                              String transactionId, String currency, String amount, String checkoutScriptUrl) {
    }
}
