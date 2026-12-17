package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * JSON of the NDC integration service booking (with ticketing): V1 {@code POST /api/FlightBooking/Book} (legacy
 * {@code models.primarytypes.FlightBookRequestDto}) and V2 {@code POST /api/v2/FlightBooking/Book}, whose request has the
 * fields of the V2 hold ({@link NdcHoldApi.HoldV2Request}). Field order and nulls as legacy Jackson 2 wrote them.
 */
public final class NdcBookApi {

    private NdcBookApi() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record BookV1Request(String supplier, String credentialsSelector, String fareConfirmResponseId,
                                Map<String, NdcPassengerApi.BookPassenger> passengersList,
                                Map<String, NdcPassengerApi.Contact> contactsList, List<NdcAncillaryApi.SelectedBundle> selectedBundles,
                                String selectedOfferId, Object bspCommissionType) {
    }

    /** Legacy {@code FlightBookResponseDto}: only what the booking keeps. Tickets and passengers share their keys. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BookResponse(@JsonAlias({"PNR", "pnr", "Pnr"}) String pnr,
                               @JsonAlias({"gdsPNR", "gdsPnr", "GdsPNR"}) String gdsPnr,
                               String bookingToken, Map<String, Ticket> tickets,
                               Map<String, Passenger> passengersList) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ticket(String ticketNumber, String carrierCode) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Passenger(PassengerName name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PassengerName(String first, String last) {
    }
}
