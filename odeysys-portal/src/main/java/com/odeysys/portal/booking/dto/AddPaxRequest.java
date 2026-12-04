package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** {@code POST /v2/booking/add-pax} body (legacy {@code AddPaxToBookRequestDto}). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AddPaxRequest(List<PassengerData> passengers) {
}
