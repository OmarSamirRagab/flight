package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code AgencyWalletConfigDto}; {@code creditAgency} came last (its field name had a capital C). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"topUpLimit", "hasReachedLimitPercentage", "limitPercentage", "hasReachedCreditTerms",
        "remainingCreditTerms", "isBlocked", "paymentMethods", "latestTransactions", "creditAgency"})
public record WalletConfig(Double topUpLimit, boolean hasReachedLimitPercentage, Double limitPercentage,
                           boolean hasReachedCreditTerms, Integer remainingCreditTerms, Boolean isBlocked,
                           List<PaymentMethod> paymentMethods, List<LatestTransaction> latestTransactions,
                           Integer creditAgency) {
}
