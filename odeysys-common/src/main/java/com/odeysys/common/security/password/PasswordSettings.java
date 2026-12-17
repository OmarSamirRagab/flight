package com.odeysys.common.security.password;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code PasswordSettings} ({@code GET /settings/password} of the portal and the admin app). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"minLength", "maxLength"})
public record PasswordSettings(Integer minLength, Integer maxLength) {
}
