package com.odeysys.portal.lookup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Legacy {@code com.tt.ts.common.modal.ResponseMessageDto}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record MessageDto(String message) {
}
