package com.odeysys.portal.setting.agent.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigInteger;

/** Monthly credit limit of an agent. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"amount", "month", "year"})
public record CreditLimit(BigInteger amount, Integer month, Integer year) {
}
