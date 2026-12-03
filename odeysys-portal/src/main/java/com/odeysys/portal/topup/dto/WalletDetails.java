package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"availableBalance", "topUpBalance", "creditTermsDays", "currentOutstanding",
        "approvedCreditLimit", "pendingAdvanceDeposit"})
public record WalletDetails(double availableBalance, double topUpBalance, int creditTermsDays,
                            double currentOutstanding, double approvedCreditLimit, double pendingAdvanceDeposit) {
}
