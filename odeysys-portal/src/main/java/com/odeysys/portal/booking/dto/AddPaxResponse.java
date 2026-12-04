package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Legacy {@code AddPaxToBookResponseDto}: the supplier's offer identity after add-pax (nulls written). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AddPaxResponse(String addPassengerDetailsOfferId, String responseId) {
}
