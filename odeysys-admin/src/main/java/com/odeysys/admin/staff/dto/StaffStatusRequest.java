package com.odeysys.admin.staff.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 1 enables, 0 disables. */
public record StaffStatusRequest(@NotNull @Min(0) @Max(1) Integer status) {
}
