package com.odeysys.portal.setting.markup;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Bodies of {@code /v2/settings/financial-markups}; JSON identical to the legacy DTOs. Airline type: 0 domestic,
 * 1 international, 2 both. Markup type: 0 amount, 1 percentage.
 */
public final class MarkupDtos {

    private MarkupDtos() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"markupType", "markupCurrency", "value"})
    public record MarkupValue(int markupType, String markupCurrency, int value) {
    }

    @JsonPropertyOrder({"domestic", "international"})
    public record AllAirlinesMarkup(MarkupValue domestic, MarkupValue international) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "allAirlinesMarkup"})
    public record AgentMarkup(int id, String name, AllAirlinesMarkup allAirlinesMarkup) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"airlineType", "markupType", "markupId", "markupCurrency", "lastModifiedOn", "value"})
    public record AirlineMarkupValue(Integer airlineType, int markupType, Integer markupId, String markupCurrency,
                                     String lastModifiedOn, int value) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "logoUrl", "markup"})
    public record AirlineMarkup(int id, String name, String logoUrl, AirlineMarkupValue markup) {
    }

    /** Legacy {@code UpdateAgentMarkupRequestDto}; {@code isAllAirlines} keeps its name on the wire. */
    public record UpdateRequest(Integer agentId, Integer markupId,
                                @JsonProperty("isAllAirlines") Boolean isAllAirlines, Integer airlineId,
                                Integer airlineType, Integer type, Integer value) {
    }
}
