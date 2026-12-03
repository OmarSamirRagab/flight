package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy field {@code IqamaNumber} came out as {@code iqamaNumber}, after the other two. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"expiryDate", "issuedCountryId", "iqamaNumber"})
public record IqamaDetails(@JsonAlias("IqamaNumber") String iqamaNumber, String expiryDate,
                           Integer issuedCountryId) {
}
