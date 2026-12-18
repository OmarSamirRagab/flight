package com.odeysys.admin.operatingcountry.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A new operating country. */
public record OperatingCountryRequest(
        @NotBlank(message = "Operating country name is required") @Size(max = 100) String operatingCountryName,
        @NotNull(message = "Country is required") Integer countryId,
        @NotNull(message = "Currency is required") Integer currencyId) {
}
