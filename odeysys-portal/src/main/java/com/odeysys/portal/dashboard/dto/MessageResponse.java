package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Legacy {@code com.tt.ts.common.modal.ResponseMessageDto}. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record MessageResponse(String message) {
}
