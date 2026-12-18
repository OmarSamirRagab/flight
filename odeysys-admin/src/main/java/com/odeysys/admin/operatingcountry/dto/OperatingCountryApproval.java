package com.odeysys.admin.operatingcountry.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @param approvalStatus 1 approve, 2 reject */
public record OperatingCountryApproval(@NotNull Integer operatingCountryId, @NotNull @Min(1) @Max(2) Integer approvalStatus,
                                       @Size(max = 225) String remarks) {
}
