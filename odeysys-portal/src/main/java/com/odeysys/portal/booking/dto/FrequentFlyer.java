package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Legacy request {@code FrequentFlyer}: legacy did not send it to the NDC service (read but unused here too). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FrequentFlyer(Integer airlineId, String flightNumber) {
}
