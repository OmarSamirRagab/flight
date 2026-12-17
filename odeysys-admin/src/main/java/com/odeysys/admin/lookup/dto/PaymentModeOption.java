package com.odeysys.admin.lookup.dto;

import java.util.List;

/**
 * A payment method (legacy {@code PaymentModeDto}).
 *
 * @param surchargePercent    default bank charge; null means the configured default
 * @param bankCharge          whether the method takes a bank charge (Banque Misr and Credit Agricole)
 * @param usageScope          1 booking, 2 top-up, 3 both
 * @param supportedCurrencies empty when the method supports all currencies
 */
public record PaymentModeOption(int id, String name, boolean paymentGateway, Double surchargePercent, boolean bankCharge,
                                Integer usageScope, boolean supportsAllCurrencies, List<String> supportedCurrencies) {
}
