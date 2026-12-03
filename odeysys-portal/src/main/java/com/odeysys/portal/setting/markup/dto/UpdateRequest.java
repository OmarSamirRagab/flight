package com.odeysys.portal.setting.markup.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Legacy {@code UpdateAgentMarkupRequestDto}; {@code isAllAirlines} keeps its name on the wire. */
public record UpdateRequest(Integer agentId, Integer markupId,
                            @JsonProperty("isAllAirlines") Boolean isAllAirlines, Integer airlineId,
                            Integer airlineType, Integer type, Integer value) {
}
