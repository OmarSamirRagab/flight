package com.odeysys.portal.topup.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Legacy {@code OnlinePaymentException}: 400 {@code {"statusCode":400,"message":...}}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FawryError(int statusCode, String message) {
}
