package com.odeysys.portal.topup.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * Card gateway settings (legacy {@code b2b.*} properties); Fawry's are in {@code FawryProperties}. No defaults: each environment
 * supplies its own values through environment variables.
 *
 * @param mpgs  Mastercard gateway accounts by key: {@code banque-misr}, {@code credit-agricole}, optionally with a
 *              currency suffix ({@code banque-misr-EGP}) used for that currency (legacy had a separate EGP account)
 */
@ConfigurationProperties("odeysys.payment")
public record PaymentGatewayProperties(Map<String, MpgsAccount> mpgs) {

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
}
