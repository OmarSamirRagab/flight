package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"domestic", "international"})
public record AllAirlinesMarkup(MarkupValue domestic, MarkupValue international) {
}
