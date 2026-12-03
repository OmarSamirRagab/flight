package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"title", "firstName", "lastName", "dateOfBirth", "email", "countryId", "gender",
        "mobileNumber", "telephoneNumber", "address", "docId", "imgId"})
public record PersonalDetails(Integer title, String firstName, String lastName, String dateOfBirth, String email,
                              Integer countryId, Integer gender, String mobileNumber, String telephoneNumber,
                              String address, String docId, String imgId) {
}
