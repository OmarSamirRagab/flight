package com.odeysys.portal.financial.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"id", "paymentMethod", "surCharge"})
public record PaymentMethod(Integer id, String paymentMethod, double surCharge) {
}
