package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Legacy request {@code Phone}: legacy read {@code number} as a {@code long}; text or a JSON number is accepted. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PassengerPhone(String code, String number) {
}
