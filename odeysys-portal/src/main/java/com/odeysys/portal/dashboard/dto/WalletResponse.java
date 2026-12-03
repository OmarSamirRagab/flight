package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code FlightWalletResponse}. Its Lombok getters made the JSON names {@code currentOutstanding} and
 * {@code reachable}, after the three plain fields.
 */
@JsonPropertyOrder({"wallet", "agencyCurrency", "blockCreditLimit", "currentOutstanding", "reachable"})
public record WalletResponse(double wallet, String agencyCurrency, boolean blockCreditLimit,
                             double currentOutstanding, boolean reachable) {
}
