package com.odeysys.admin.operatingcountry.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param countryId      null keeps the stored country; the same for {@code currencyId}
 * @param approvalStatus 0 or null send for approval, 1 approve, 2 reject
 */
public record OperatingCountryUpdate(
        @NotBlank(message = "operatingCountryName is required") @Size(max = 100) String operatingCountryName,
        Integer countryId, Integer currencyId, @Min(0) @Max(2) Integer approvalStatus,
        @NotBlank(message = "remarks is required") @Size(max = 225) String remarks) {
}
