package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"expiryDate", "issuedCountryId", "nationalIdNumber"})
public record NationalIdDetails(@JsonAlias("NationalIdNumber") String nationalIdNumber, String expiryDate,
                                Integer issuedCountryId) {
}
