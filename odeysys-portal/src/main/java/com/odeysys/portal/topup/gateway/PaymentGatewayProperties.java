package com.odeysys.portal.topup.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * Payment gateway settings (legacy {@code b2b.*} and {@code FAWRY_*} properties). No defaults: each environment
 * supplies its own values through environment variables.
 *
 * @param mpgs  Mastercard gateway accounts by key: {@code banque-misr}, {@code credit-agricole}, optionally with a
 *              currency suffix ({@code banque-misr-EGP}) used for that currency (legacy had a separate EGP account)
 * @param fawry Fawry pay-at-outlet settings
 */
@ConfigurationProperties("odeysys.payment")
public record PaymentGatewayProperties(Map<String, MpgsAccount> mpgs, Fawry fawry) {

    /**
     * @param sessionUrl   POST: create / initiate the checkout session
     * @param orderUrl     GET: retrieve the order; {@code {orderId}} is replaced
     * @param captureUrl   PUT: capture; {@code {orderId}} and {@code {transactionId}} are replaced
     * @param merchant     merchant id (sent back to the browser checkout)
     * @param merchantName name shown on the hosted page (Credit Agricole)
     * @param username     API user ({@code merchant.<id>})
     * @param password     API password
     * @param timeoutMs    connect and read timeout
     */
    public record MpgsAccount(String sessionUrl, String orderUrl, String captureUrl, String merchant,
                              String merchantName, String username, String password, Integer timeoutMs) {
    }

    /**
     * @param merchantCode   Fawry merchant code
     * @param secureKey      Fawry secure key (signatures)
     * @param paymentUrl     charge endpoint
     * @param statusUrl      payment status endpoint
     * @param callbackUrl    public URL of {@code /odeysysportal/update-fawry-payment-status} given to Fawry
     */
    public record Fawry(String merchantCode, String secureKey, String paymentUrl, String statusUrl, String callbackUrl) {
    }
}
