package com.odeysys.admin.registration.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code status}: 1 in progress, 2 approved, 3 rejected. */
public record RegistrationStatusRequest(@Size(max = 500) String remarks, @NotNull @Min(1) @Max(3) Integer status) {
}
