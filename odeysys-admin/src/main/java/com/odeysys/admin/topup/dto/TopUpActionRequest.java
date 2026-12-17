package com.odeysys.admin.topup.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** {@code status}: 1 approve, 2 reject. */
public record TopUpActionRequest(@NotBlank String refNo, @NotNull String remark, @NotNull @Min(1) @Max(2) Integer status) {
}
