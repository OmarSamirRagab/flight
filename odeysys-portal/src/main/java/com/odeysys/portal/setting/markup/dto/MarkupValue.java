package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"markupType", "markupCurrency", "value"})
public record MarkupValue(int markupType, String markupCurrency, int value) {
}
