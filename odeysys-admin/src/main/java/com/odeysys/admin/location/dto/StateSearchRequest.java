package com.odeysys.admin.location.dto;

import jakarta.validation.constraints.NotNull;

/** Name and code may be a part; {@code countryId} 0 and {@code status} -1 mean any. */
public record StateSearchRequest(String name, String code, int countryId, @NotNull Integer status) {
}
