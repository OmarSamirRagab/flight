package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"personalDetails", "passportDetails", "iqamaDetails", "nationalIdDetails"})
public record TravellerDetails(PersonalDetails personalDetails, PassportDetails passportDetails,
                               IqamaDetails iqamaDetails, NationalIdDetails nationalIdDetails) {
}
