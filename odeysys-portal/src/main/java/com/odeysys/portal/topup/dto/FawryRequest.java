package com.odeysys.portal.topup.dto;

public record FawryRequest(Double amount, Double surChargeAmount, String phoneNo, String email, String remarks) {
}
