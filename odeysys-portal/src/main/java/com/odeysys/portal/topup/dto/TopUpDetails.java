package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"walletDetails", "agencyWalletConfig"})
public record TopUpDetails(WalletDetails walletDetails, WalletConfig agencyWalletConfig) {
}
