package com.odeysys.portal.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code com.tt.nc.v2.model.ResponseMessageDto} (NON_NULL). Legacy wrote {@code statusText} from Spring 4's
 * {@code HttpStatus.toString()}, which is just "200".
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"status", "statusText", "message"})
public record StatusMessage(Integer status, String statusText, String message) {
}
