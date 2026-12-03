package com.odeysys.common.flight.model;

/** An airport code or country id of a {@link BlackoutRule}; {@code source} true = origin. */
public record BlackoutPlace(String value, boolean source) {
}
