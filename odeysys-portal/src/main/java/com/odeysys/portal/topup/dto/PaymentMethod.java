package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"id", "surCharge"})
public record PaymentMethod(int id, double surCharge) {
}
