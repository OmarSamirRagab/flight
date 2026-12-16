package com.odeysys.portal.financial.model;

import java.math.BigDecimal;
import java.util.Arrays;

/**
 * An active payment mode of an organization (agency or branch).
 *
 * @param organizationScope   where the agency / branch allows it: 1 booking, 2 top-up, 3 or null both
 * @param modeScope           where the Payment Methods screen allows it, same codes
 * @param organizationPercent bank charge % set on the organization; null = inherit
 * @param bankPercent         the bank's own default %; null = the configured default
 * @param currencies          null = every currency, otherwise the comma-separated codes it is limited to ("" = none)
 */
public record PaymentMode(int id, String name, boolean throughGateway, Integer organizationScope, Integer modeScope,
                          BigDecimal organizationPercent, BigDecimal bankPercent, String currencies) {

    /** Enabled for bookings, or for top-ups, by both the organization and the Payment Methods screen. */
    public boolean allowedFor(boolean topUp) {
        return allowed(organizationScope, topUp) && allowed(modeScope, topUp);
    }

    /** An unknown currency (none on the session) is not filtered, so a missing value never hides a method. */
    public boolean supports(String currency) {
        if (currencies == null || currency == null || currency.isBlank()) {
            return true;
        }
        return Arrays.stream(currencies.split(",")).anyMatch(code -> code.trim().equalsIgnoreCase(currency.trim()));
    }

    private static boolean allowed(Integer scope, boolean topUp) {
        return scope == null || scope == 3 || scope == (topUp ? 2 : 1);
    }
}
