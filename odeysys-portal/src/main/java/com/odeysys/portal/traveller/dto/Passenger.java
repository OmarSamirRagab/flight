package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "title", "firstName", "lastName", "fullName", "branchId", "agencyId", "gender",
        "genderCode", "nationality", "nationalityCode", "nationalityId", "nationalId", "iqama", "passport", "email",
        "phone", "dob", "age"})
public record Passenger(int id, Integer title, String firstName, String lastName, String fullName, String branchId,
                        String agencyId, String gender, Integer genderCode, String nationality,
                        String nationalityCode, Integer nationalityId, Document nationalId, Document iqama,
                        Document passport, String email, String phone, String dob, Integer age) {
}
