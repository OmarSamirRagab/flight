package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Legacy request {@code Name}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PassengerName(String firstName, String lastName) {
}
