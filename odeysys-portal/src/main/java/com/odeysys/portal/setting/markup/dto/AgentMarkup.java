package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "allAirlinesMarkup"})
public record AgentMarkup(int id, String name, AllAirlinesMarkup allAirlinesMarkup) {
}
