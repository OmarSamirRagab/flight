package com.odeysys.common.reissue.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** core-services' reissue wire models (ttesb-tt {@code models/primarytypes/reissue}). */
public final class ReissueWire {

    private ReissueWire() {
    }

    /** Legacy {@code ExchangeEligibilityRequest}. */
    public record EligibilityRequest(String supplier, String credential, String pnr, String passengerLastName,
                                     String bookingToken) {}

    /** Legacy {@code ExchangeEligibilityResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EligibilityResponse(@JsonProperty("isChangeable") boolean changeable,
                                      @JsonProperty("isAllSegmentsRequired") boolean allSegmentsRequired,
                                      @JsonProperty("isAllPassengersRequired") boolean allPassengersRequired,
                                      String responseId) {}

    /** Legacy {@code SearchCriteria}: one changed journey; {@code journeySeq} is its 1-based position. */
    public record SearchCriteria(String origin, String destination, String date, Integer cabinClass,
                                 Integer journeySeq) {}

    /** Legacy {@code ExchangeOptionsRequest}. */
    public record ReshopRequest(String supplier, String credential, List<SearchCriteria> searchCriteria,
                                String responseId) {}

    /** Legacy {@code ExchangeQuoteRequest}. */
    public record RepriceRequest(String supplier, String credential, String offerId, String responseId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Money(BigDecimal amount, String currency) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Tax(String code, Money amount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Journey(String origin, String destination, int numberOfStops, List<String> segmentRefIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FlightSegment(String origin, String destination, String departureDateTime, String arrivalDateTime,
                                String departureTerminal, String arrivalTerminal, Integer flightTime,
                                String operatingCarrierCode, String operatingFlightNumber,
                                String marketingCarrierCode, String marketingFlightNumber, String equipment) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceClass(String priceClassName, String fareDescription, List<String> rulesAndPenalties) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Baggage(String carryOnBaggage, String checkInBaggage) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SegmentDetail(String segmentRefId, String priceClassRefId, String baggageDetailsRefId,
                                String cabinCode, String rbd) {}

    /** Per passenger figures: one passenger's, multiplied by {@code passengerQuantity} on mapping. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PassengerFare(String passengerTypeCode, Integer passengerQuantity, Money paxTotalTaxAmount,
                                Money paxBaseAmount, List<Tax> taxesAndFees, List<SegmentDetail> segmentDetails) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PassengerAmount(String passengerTypeCode, Integer passengerQuantity, Money paxTotalAmount,
                                  Money paxBaseAmount, Money paxTotalTaxAmount, Money penalty, List<Tax> taxesAndFees) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Price(Money totalAmount, Money totalTaxAmount, Money totalBaseAmount, List<Tax> taxesAndFees) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ModifyPrice(Money totalPayableWithoutPenalty, Money taxDifference, Money baseDifference,
                              Money penalty, Money totalPayable, List<Tax> taxesAndFees,
                              List<PassengerAmount> passengerFareBreakdown) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Offer(String offerId, @JsonProperty("isRepriceRequired") boolean repriceRequired,
                        @JsonProperty("isFareConfirmRequired") boolean fareConfirmRequired,
                        List<String> offerJourneys, List<PassengerFare> passengerFareBreakdown, Price priceDetails,
                        ModifyPrice modifyPrice) {}

    /** Legacy {@code ExchangeOptionsResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReshopResponse(String responseId, Map<String, Journey> journeys,
                                 Map<String, FlightSegment> flightSegments, Map<String, PriceClass> priceClasses,
                                 Map<String, Baggage> baggageDetails, List<Offer> offers, Long searchResultsLiveTime) {}

    /** Legacy {@code ExecuteExchangeRequest}: the latest reprice's pair, else the reshop's. */
    public record ExchangeRequest(String supplier, String credential, String responseId, String offerId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ticket(String ticketStatus, String ticketNumber, String carrierCode) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExchangePassenger(Name name, String birthDate, TravelDocument travelDocument) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Name(String first, String last) {}

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record TravelDocument(String documentNumber) {}
    }

    /** Legacy {@code ExchangeResultResponse}; tickets and passengers share their keys. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExchangeResult(String supplier, String pnr, @JsonProperty("gdsPNR") String gdsPnr,
                                 String bookingToken, Map<String, Ticket> tickets,
                                 Map<String, ExchangePassenger> passengersList) {}

    /** Legacy {@code ExchangeQuoteResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RepriceResponse(String responseId, String supplier, Map<String, Journey> journeys,
                                  Map<String, FlightSegment> flightSegments, Map<String, PriceClass> priceClasses,
                                  Map<String, Baggage> baggageDetails, Offer selectedOffer) {}
}
