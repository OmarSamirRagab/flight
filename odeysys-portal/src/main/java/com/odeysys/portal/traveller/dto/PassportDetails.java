package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"passportNumber", "expiryDate", "issuedCountryId"})
public record PassportDetails(String passportNumber, String expiryDate, Integer issuedCountryId) {
}
