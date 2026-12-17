package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * JSON of the NDC integration service hold: V1 {@code POST /api/FlightBooking/Hold} (legacy
 * {@code models.primarytypes.FlightBookAndHoldRequestDto}, passengers and contacts in the body) and V2
 * {@code POST /api/v2/FlightBooking/Hold} (legacy {@code ndcintegration.v2...FlightBookAndHoldRequestDto}, no passengers:
 * add-pax registered them). Field order and nulls as legacy Jackson 2 wrote them.
 */
public final class NdcHoldApi {

    private NdcHoldApi() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record HoldV1Request(String supplier, String credentialsSelector, String fareConfirmResponseId,
                                Map<String, NdcPassengerApi.BookPassenger> passengersList,
                                Map<String, NdcPassengerApi.Contact> contactsList, List<NdcAncillaryApi.SelectedBundle> selectedBundles,
                                String selectedOfferId, Object bspCommissionType, String correlationId) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record HoldV2Request(String supplier, String credentialsSelector, String fareConfirmResponseId,
                                List<NdcAncillaryApi.SelectedBundle> selectedBundles, String selectedOfferId, Object bspCommissionType,
                                String correlationId, Map<String, NdcFareCheck.Services> passengersSelectedAncillaries,
                                Map<String, NdcFareCheck.Seats> passengersSelectedSeats, boolean sendEmailNotification) {
    }

    /** Legacy {@code FlightBookAndHoldResponseDto}: only what the booking keeps. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HoldResponse(@JsonAlias({"PNR", "pnr", "Pnr"}) String pnr,
                               @JsonAlias({"gdsPNR", "gdsPnr", "GdsPNR"}) String gdsPnr,
                               String bookingToken) {
    }
}
