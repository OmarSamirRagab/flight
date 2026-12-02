package com.odeysys.portal.traveller;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Bodies of {@code /v2/travellers-details}; JSON identical to the legacy DTOs. Dates are {@code dd/MM/yyyy}, phones
 * {@code code-number}, {@code docId}/{@code imgId} an uploaded-file uuid (request) or the stored path (response).
 */
public final class TravellerDtos {

    private TravellerDtos() {
    }

    /** One row of the list (legacy {@code TravellerSearchResponse}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "phoneNo", "email", "nationality", "status"})
    public record TravellerRow(int id, String name, String phoneNo, String email, String nationality, Integer status) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"personalDetails", "passportDetails", "iqamaDetails", "nationalIdDetails"})
    public record TravellerDetails(PersonalDetails personalDetails, PassportDetails passportDetails,
                                   IqamaDetails iqamaDetails, NationalIdDetails nationalIdDetails) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"title", "firstName", "lastName", "dateOfBirth", "email", "countryId", "gender",
            "mobileNumber", "telephoneNumber", "address", "docId", "imgId"})
    public record PersonalDetails(Integer title, String firstName, String lastName, String dateOfBirth, String email,
                                  Integer countryId, Integer gender, String mobileNumber, String telephoneNumber,
                                  String address, String docId, String imgId) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"passportNumber", "expiryDate", "issuedCountryId"})
    public record PassportDetails(String passportNumber, String expiryDate, Integer issuedCountryId) {
    }

    /** Legacy field {@code IqamaNumber} came out as {@code iqamaNumber}, after the other two. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"expiryDate", "issuedCountryId", "iqamaNumber"})
    public record IqamaDetails(@JsonAlias("IqamaNumber") String iqamaNumber, String expiryDate,
                               Integer issuedCountryId) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"expiryDate", "issuedCountryId", "nationalIdNumber"})
    public record NationalIdDetails(@JsonAlias("NationalIdNumber") String nationalIdNumber, String expiryDate,
                                    Integer issuedCountryId) {
    }

    public record StatusRequest(Integer status) {
    }
}
