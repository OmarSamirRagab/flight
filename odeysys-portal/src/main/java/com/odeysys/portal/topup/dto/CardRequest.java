package com.odeysys.portal.topup.dto;

public record CardRequest(String currencyCode, Double amount, Double surChargeAmount, String returnUrl,
                          String cancelUrl) {
}
