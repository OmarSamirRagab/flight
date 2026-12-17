package com.odeysys.admin.operatingcountry.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One operating country of the list; {@code groupedName} is {@code name(country)}. Null fields are left out. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"operatingCountryId", "operatingCountryName", "countryId", "status", "countryName", "currencyName",
        "approvalStatus", "groupedName"})
public record OperatingCountryRow(Integer operatingCountryId, String operatingCountryName, Integer countryId,
                                  Integer status, String countryName, String currencyName, Integer approvalStatus,
                                  String groupedName) {
}
