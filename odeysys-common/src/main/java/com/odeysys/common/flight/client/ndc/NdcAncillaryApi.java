package com.odeysys.common.flight.client.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/** JSON of the NDC integration service's bundle calls (legacy {@code ServiceQuoteRequestDto / ServiceQuoteResponseDto}). */
final class NdcAncillaryApi {

    private NdcAncillaryApi() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record BundleRequest(String fareConfirmResponseId, String supplier, String credentialsSelector,
                         String selectedOfferId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BundleResponse(Map<String, JourneyBundles> offerJourneys,
                          @JsonAlias("BundleChoices") Map<String, Bundle> bundleChoices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record JourneyBundles(String origin, String destination, List<String> bundleReferences, List<Bundle> bundleTypes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Bundle(String bundleCode, String bundleName, List<BundlePrice> bundlePrices, List<String> includedServices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record BundlePrice(String passengerType, NdcSearchApi.Money totalPrice, NdcSearchApi.Money totalTax,
                       NdcSearchApi.Money feePrice) {
    }

    /** Seat map and ancillaries (legacy {@code RetrieveSeatMapRequestForSupplier}, {@code AncillaryRequestDto}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record ExtrasRequest(String supplier, String credentialsSelector, String responseId, String selectedOfferId,
                         List<SelectedBundle> selectedBundles) {
    }

    record SelectedBundle(String journeyKey, String selectedBundleCode) {
    }

    /** Legacy v2 {@code AncillaryResponseDto}; "Availabilty" is the service's spelling. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AncillaryResponse(@JsonProperty("isFareCheckRequired") boolean isFareCheckRequired, String offerId,
                             String responseId, Map<String, NdcSearchApi.Journey> journeys,
                             Map<String, NdcSearchApi.Segment> flightSegments,
                             Map<String, PassengerAvailability> passengersAncillariesAvailabilty,
                             Map<String, List<Ancillary>> segmentsAncillariesDetails,
                             Map<String, List<Ancillary>> journeysAncillariesDetails) {
    }

    /** The service codes the passenger may buy, by segment id and by journey id. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record PassengerAvailability(String passengerTypeCode, Name name,
                                 Map<String, List<String>> segmentAncillariesAvailability,
                                 Map<String, List<String>> journeyAncillariesAvailability) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Name(String first, String middle, String last) {
    }

    /** @param ancillaryCategory {@code Baggage}, {@code Meal} or another service */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Ancillary(String name, String code, NdcSearchApi.Money price, String description, int availableCount,
                     String ancillaryCategory) {
    }

    /** Legacy {@code RetrieveSeatMapResponseFromSupplier}; maps by segment id and passenger key. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatMapResponse(Map<String, SeatSegment> flightSegments, Map<String, SeatPassenger> passengersDetails,
                           Map<String, SeatDetails> seatMapDetails, String offerId, String responseId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatSegment(String origin, String destination, String departureDateTime, String arrivalDateTime,
                       String departureTerminal, String arrivalTerminal, String flightTime, String operatingCarrierCode,
                       String operatingFlightNumber, String marketingFlightNumber, String equipment) {
    }

    /** @param passengersSeatMapAvailability segment id, then deck, then seat codes */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatPassenger(String documentNumber, Map<String, Map<String, List<String>>> passengersSeatMapAvailability) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatDetails(Map<String, CabinLayout> cabinLayoutsByDeck, List<SeatRow> rows) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CabinLayout(List<Zone> zones) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Zone(String zoneId, List<String> columns, String cabinClass) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatRow(Integer rowNumber, String deck, String zoneId, List<SeatCell> cells) {
    }

    /** @param cellCategory {@code Seat}, {@code Aisle}, {@code Lavatory} or {@code NoSeat} */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatCell(String cellCategory, String column, CellDetails cellDetails) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CellDetails(String cellID, String cellCode, String cellAvailability, SeatPrice seatPriceDetails,
                       Map<String, SeatPrice> seatPriceDetailsByPassenger, List<Characteristic> cellCharacteristics) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SeatPrice(NdcSearchApi.Money totalPrice) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Characteristic(String padisCode, String description) {
    }
}
