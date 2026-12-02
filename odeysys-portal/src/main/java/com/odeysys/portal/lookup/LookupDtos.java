package com.odeysys.portal.lookup;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Response shapes of the lookup endpoints, identical to the legacy DTOs. */
public final class LookupDtos {

    private LookupDtos() {
    }

    /** Legacy {@code ResultDTO}: {@code code} is left out when null (states, cities). */
    @JsonPropertyOrder({"id", "name", "code"})
    public record ResultDto(Integer id, String name, @JsonInclude(JsonInclude.Include.NON_NULL) String code) {
    }

    /** Legacy {@code AirlineDto}: {@code code} is never filled and is always written as null. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "code"})
    public record AirlineDto(int id, String name, String code) {
    }

    /** Legacy {@code com.tt.ts.common.modal.ResponseMessageDto}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record MessageDto(String message) {
    }

    /** Legacy {@code SettingsRsp} (NON_NULL; {@code statusCode} first, from its superclass). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"statusCode", "message", "actionKey", "actionValue"})
    public record SettingDto(int statusCode, String message, String actionKey, String actionValue) {
    }
}
