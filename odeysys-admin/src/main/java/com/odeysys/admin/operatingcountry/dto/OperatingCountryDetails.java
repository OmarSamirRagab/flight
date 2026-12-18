package com.odeysys.admin.operatingcountry.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One operating country for the edit page. Null fields are left out; {@code remarks} is never null. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OperatingCountryDetails(int operatingCountryId, String operatingCountryName, Integer countryId,
                                      Integer currencyId, String remarks, String countryName, String currencyName) {
}
