package com.odeysys.common.flight.offer;

import java.math.BigDecimal;

public record Money(BigDecimal amount, String currency) {
}
