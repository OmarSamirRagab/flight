package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "logoUrl", "markup"})
public record AirlineMarkup(int id, String name, String logoUrl, AirlineMarkupValue markup) {
}
