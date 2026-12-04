package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * JSON of the NDC integration service {@code POST /api/v2/Passenger/AddPassengerDetails} (legacy
 * {@code ndcintegration.v2.models.primarytypes.PaxRequestDto / PaxResponseDto} and their {@code sharedtypes}). Field
 * order and null handling as legacy Jackson 2 wrote them: declaration order, nulls written, enums by name.
 */
public final class NdcPassengerApi {

    private NdcPassengerApi() {
    }

    /** Passengers and contacts keyed by the same reference ({@code "0"}, {@code "1"}, ...). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record PaxRequest(String supplier, String credentialsSelector, String responseId, String selectedOfferId,
                             Map<String, BookPassenger> passengersList, Map<String, Contact> contactsList) {
    }

    /**
     * Legacy {@code BookPassengerType}.
     *
     * @param title            {@code None, MR, MRS, MS, MISS, MSTR, INFANT}
     * @param gender           {@code None, Male, Female}
     * @param passengerTypeCode {@code None, ADT, CHD, INF}
     * @param parentPaxRefId   an infant's adult, by that adult's reference
     * @param bspCommissionType never set by add-pax (written as null)
     * @param age              never set by add-pax (written as null)
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record BookPassenger(String title, Name name, String birthDate, String gender, String passengerTypeCode,
                                String contactRefId, TravelDocument travelDocument, String parentPaxRefId,
                                String nationality, String residentCountry, Object bspCommissionType, Integer age) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Name(String first, String middle, String last) {
    }

    /** Legacy {@code TravelDocumentType}; {@code documentType} is {@code None, Passport, IQAMA, NationalId}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record TravelDocument(Name name, String nationality, String expirationDate, String issuanceDate,
                                 String documentNumber, String documentType, String gender, String birthCountry,
                                 String birthDate, String issuanceCountryCode) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Contact(String email, Phone phone, Address address) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Phone(String type, String countryDialingCode, String phoneNumber) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Address(String line1, String line2, String city, String countryCode) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaxResponse(String offerId, String responseId) {
    }
}
