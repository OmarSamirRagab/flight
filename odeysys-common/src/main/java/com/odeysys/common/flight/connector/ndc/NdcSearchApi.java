package com.odeysys.common.flight.connector.ndc;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * JSON of the NDC integration service {@code POST /api/FlightSearch/Search} (legacy
 * {@code models.primarytypes.AirSearchRequestDto / AirSearchResponseDto} and their {@code sharedtypes}). Only the
 * fields this app reads are declared on responses; unknown fields are ignored.
 */
public final class NdcSearchApi {

    private NdcSearchApi() {
    }

    /**
     * Request as legacy Jackson 2 wrote it: nulls included, and the debug flag under both names its accessors
     * produced ({@code isDebug()} → {@code debug}, {@code getIsDebug()} → {@code isDebug}).
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record SearchRequest(
            String supplier,
            String credentialsSelector,
            List<Criterion> searchCriteria,
            List<Passenger> passengers,
            @JsonProperty("debug") boolean debug,
            @JsonProperty("isDebug") boolean isDebug,
            List<Code> promoCodes,
            List<Code> dealCode,
            boolean applyUpselling) {
    }

    /** @param date {@code yyyy-MM-dd} */
    public record Criterion(String origin, String destination, String date) {
    }

    public record Passenger(String passengerTypeCode, int count) {
    }

    public record Code(String code) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SearchResponse(
            String responseId,
            String supplier,
            Map<String, Journey> journeys,
            Map<String, Segment> flightSegments,
            Map<String, PriceClass> priceClasses,
            Map<String, Baggage> baggageDetails,
            List<Offer> offers) {
    }

    /** {@code POST /api/FlightSearch/UpSelling} request (legacy {@code models.primarytypes.UpsellingRequestDto}). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record UpsellRequest(String supplier, String credentialsSelector, String searchResponseId,
                                String selectedOfferId) {
    }

    /** Same maps as a search answer; the offers are under {@code upsellOffers}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UpsellResponse(
            String responseId,
            String supplier,
            Map<String, Journey> journeys,
            Map<String, Segment> flightSegments,
            Map<String, PriceClass> priceClasses,
            Map<String, Baggage> baggageDetails,
            List<Offer> upsellOffers) {

        public SearchResponse asSearchResponse() {
            return new SearchResponse(responseId, supplier, journeys, flightSegments, priceClasses, baggageDetails,
                    upsellOffers);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Journey(String origin, String destination, int numberOfStops, List<String> segmentRefIds) {
    }

    /** Date-times as the supplier sent them, {@code yyyy-MM-ddTHH:mm:ss} with an optional offset. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Segment(
            String origin,
            String destination,
            String departureDateTime,
            String arrivalDateTime,
            String departureTerminal,
            String arrivalTerminal,
            int flightTime,
            String operatingCarrierCode,
            String operatingFlightNumber,
            String marketingCarrierCode,
            String marketingFlightNumber,
            String equipment) {
    }

    /** @param fareDescription {@code PublicFare}, {@code PrivateFare}, {@code NegoFare}, {@code CorporateFare} or {@code None} */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceClass(String priceClassName, String fareDescription, List<String> rulesAndPenalties) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Baggage(String carryOnBaggage, String checkInBaggage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Offer(
            String offerId,
            List<String> offerJourneys,
            List<PaxBreakdown> passengerFareBreakdown,
            PriceDetails priceDetails,
            @JsonAlias("Refundability") String refundability) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaxBreakdown(
            String passengerTypeCode,
            Money paxTotalTaxAmount,
            Money paxBaseAmount,
            List<Tax> taxesAndFees,
            List<SegmentDetail> segmentDetails) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SegmentDetail(String segmentRefId, String priceClassRefId, String baggageDetailsRefId,
                                String cabinCode, String rbd) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceDetails(Money totalAmount, Money totalTaxAmount, Money totalBaseAmount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Money(BigDecimal amount, String currency) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Tax(String code, Money amount) {
    }

    /** Error body (legacy {@code refactor.types.ErrorType}). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorBody(String errorCode, String errorMessage, List<ErrorContext> context) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorContext(String name, String value) {
    }
}
