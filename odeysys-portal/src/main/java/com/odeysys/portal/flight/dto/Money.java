package com.odeysys.portal.flight.dto;

import java.math.BigDecimal;

public record Money(BigDecimal amount, String currency) {
}
