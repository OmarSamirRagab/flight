package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "amount", "date", "mode", "status"})
public record LatestTransaction(String id, BigDecimal amount, String date, int mode, int status) {
}
