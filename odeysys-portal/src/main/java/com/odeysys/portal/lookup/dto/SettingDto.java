package com.odeysys.portal.lookup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code SettingsRsp} (NON_NULL; {@code statusCode} first, from its superclass). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"statusCode", "message", "actionKey", "actionValue"})
public record SettingDto(int statusCode, String message, String actionKey, String actionValue) {
}
