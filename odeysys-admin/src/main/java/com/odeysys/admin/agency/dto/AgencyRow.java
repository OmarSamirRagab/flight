package com.odeysys.admin.agency.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One line of the agency search; {@code id} is the agency's group and {@code code} its organization id. */
@JsonPropertyOrder({"id", "name", "code", "countryName", "cityName", "branchName", "status", "approvalStatus"})
public record AgencyRow(Integer id, String name, String code, String countryName, String cityName, String branchName,
                        Integer status, Integer approvalStatus) {
}
