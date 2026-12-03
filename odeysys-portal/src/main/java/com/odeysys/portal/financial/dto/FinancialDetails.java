package com.odeysys.portal.financial.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"walletBalance", "topUpBalance", "creditLimit", "walletBlocked", "reachCreditLimit",
        "reachDayOutStandingLimit", "warningMessages", "currencyCode"})
public record FinancialDetails(Double walletBalance, Double topUpBalance, Double creditLimit, boolean walletBlocked,
                               boolean reachCreditLimit, boolean reachDayOutStandingLimit,
                               List<String> warningMessages, String currencyCode) {

    public static FinancialDetails empty() {
        return new FinancialDetails(null, null, null, false, false, false, null, null);
    }
}
