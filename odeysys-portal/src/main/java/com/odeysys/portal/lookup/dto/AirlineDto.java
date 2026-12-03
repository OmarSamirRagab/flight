package com.odeysys.portal.lookup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code AirlineDto}: {@code code} is never filled and is always written as null. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "code"})
public record AirlineDto(int id, String name, String code) {
}
