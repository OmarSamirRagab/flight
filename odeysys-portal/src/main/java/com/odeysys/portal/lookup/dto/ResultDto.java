package com.odeysys.portal.lookup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code ResultDTO}: {@code code} is left out when null (states, cities). */
@JsonPropertyOrder({"id", "name", "code"})
public record ResultDto(Integer id, String name, @JsonInclude(JsonInclude.Include.NON_NULL) String code) {
}
