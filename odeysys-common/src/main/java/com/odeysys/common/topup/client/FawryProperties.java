package com.odeysys.common.topup.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fawry pay-at-outlet settings (legacy {@code FAWRY_*} properties). No defaults: each environment supplies its own.
 *
 * @param merchantCode Fawry merchant code
 * @param secureKey    Fawry secure key (signatures)
 * @param paymentUrl   charge endpoint
 * @param statusUrl    payment status endpoint
 * @param callbackUrl  public URL of {@code /odeysysportal/update-fawry-payment-status} given to Fawry
 */
@ConfigurationProperties("odeysys.payment.fawry")
public record FawryProperties(String merchantCode, String secureKey, String paymentUrl, String statusUrl,
                              String callbackUrl) {

    /** Without the secure key, which a record would print. */
    @Override
    public String toString() {
        return "FawryProperties[merchantCode=" + merchantCode + ", statusUrl=" + statusUrl + "]";
    }
}
