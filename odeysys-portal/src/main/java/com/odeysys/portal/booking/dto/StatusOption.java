package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code BookingStatusResponse}. */
@JsonPropertyOrder({"id", "name"})
public record StatusOption(int id, String name) {
}
