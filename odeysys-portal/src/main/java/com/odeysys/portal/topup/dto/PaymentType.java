package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code PaymentTypeDto}. */
@JsonPropertyOrder({"code", "type"})
public record PaymentType(int code, String type) {
}
