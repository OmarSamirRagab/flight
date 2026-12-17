package com.odeysys.admin.agency.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Status -1 means any; an absent or empty list does not filter. */
public record AgencySearchRequest(String agencyName, String agencyCode, List<Integer> countryIds,
                                  List<Integer> stateIds, List<Integer> cityIds, List<Integer> branchIds,
                                  @NotNull @Min(-1) @Max(1) Integer status) {
}
