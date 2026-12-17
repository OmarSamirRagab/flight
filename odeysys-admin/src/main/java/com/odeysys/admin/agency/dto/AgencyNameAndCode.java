package com.odeysys.admin.agency.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"agencyName", "agencyCode"})
public record AgencyNameAndCode(String agencyName, String agencyCode) {
}
