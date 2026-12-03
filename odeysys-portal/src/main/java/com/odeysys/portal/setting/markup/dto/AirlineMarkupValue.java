package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"airlineType", "markupType", "markupId", "markupCurrency", "lastModifiedOn", "value"})
public record AirlineMarkupValue(Integer airlineType, int markupType, Integer markupId, String markupCurrency,
                                 String lastModifiedOn, int value) {
}
