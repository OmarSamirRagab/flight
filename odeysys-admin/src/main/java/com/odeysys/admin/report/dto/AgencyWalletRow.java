package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;

/**
 * One branch or agency of the agency wallet report (legacy {@code AgencyWalletReportResponseDto}).
 *
 * @param id                   position in the page, from 1
 * @param agentName            the organization's name
 * @param rateOfExchange       1.0 in its own currency, -1.0 when no rate is known (amounts then in its own currency)
 * @param creditLimit          amounts with 3 decimals, in {@code currencyName}
 * @param firstTransactionDate as legacy {@code Timestamp.toString()}, null without one
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "branchName", "agentName", "currencyName", "rateOfExchange", "organizationCode", "isBlocked",
        "creditLimit", "outStandingBalance", "daysOutStanding", "creditTerms", "topUpBalance", "pendingTopUp", "netAmount",
        "firstTransactionDate", "lastTransactionDate", "countryName", "stateName", "cityName"})
public record AgencyWalletRow(Integer id, String branchName, String agentName, String currencyName, Double rateOfExchange,
                              String organizationCode, Boolean isBlocked, BigDecimal creditLimit,
                              BigDecimal outStandingBalance, Integer daysOutStanding, Integer creditTerms,
                              BigDecimal topUpBalance, BigDecimal pendingTopUp, BigDecimal netAmount,
                              String firstTransactionDate, String lastTransactionDate, String countryName, String stateName,
                              String cityName) {
}
