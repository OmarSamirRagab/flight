package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One row of the list (legacy {@code TravellerSearchResponse}). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "phoneNo", "email", "nationality", "status"})
public record TravellerRow(int id, String name, String phoneNo, String email, String nationality, Integer status) {
}
