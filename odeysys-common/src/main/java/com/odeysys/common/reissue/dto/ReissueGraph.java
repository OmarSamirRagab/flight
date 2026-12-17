package com.odeysys.common.reissue.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * The reissue offer graph in the legacy v2 JSON ({@code ReissueOfferGraphDto} and the {@code dto/base} types it holds),
 * property for property. The browser sends a selected offer back on cache-offer, so every type reads its own JSON.
 */
public final class ReissueGraph {

    private ReissueGraph() {
    }

    /** Legacy {@code MoneyDto}. */
    public record Money(BigDecimal amount, String currency) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Airport(String airportCode, String airportName, String cityName,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String countryName) {}

    /** @param airlineType never sent: 0 LCC, 1 GDS, else both, null when unknown */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Carrier(String code, String name, @JsonInclude(JsonInclude.Include.NON_NULL) String flightNumber,
                          @JsonIgnore Integer airlineType) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Segment(Airport origin, Airport destination, String departureDateTime, String arrivalDateTime,
                          String departureTerminal, String arrivalTerminal, int flightTimeInMinutes,
                          Carrier operatingCarrier, Carrier marketingCarrier, Carrier platingCarrier,
                          String equipment, Integer availableSeats) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Journey(String origin, String destination, int numberOfStops, List<String> segmentReferenceIds,
                          String cabinClass) {

        public Journey withCabinClass(String value) {
            return new Journey(origin, destination, numberOfStops, segmentReferenceIds, value);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceClass(String priceClassName, String fareType, String serviceClass,
                             List<String> rulesAndPenalties) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Baggage(String carryOnBaggage, String checkInBaggage) {}

    /** Legacy {@code PriceDetailsTypeDto} without its always-absent optional parts. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceDetails(Money totalTaxAndFeesAmount, Money totalBaseAmount, Money discountAmount,
                               Money serviceChargeAmount, Money totalWithoutRuleEngineAmount,
                               Money totalWithDiscountAmount, Money totalWithServiceChargeAmount,
                               Money totalOfferAmount, Money totalOfferAmountRoundedUp) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SegmentDetails(String segmentReferenceId, String priceClassReferenceId,
                                 String baggageDetailsReferenceId, String cabinClass, String rbd) {}

    /** Legacy {@code PassengerFareBreakdownDto}; @param typeCode a legacy {@code PaxTypeEnum} name or null */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PassengerFare(String typeCode, int numberOfPassengers, Money totalTaxesAndFeesAmount,
                                Money totalBaseAmount, Money totalBaseWithDiscountAmount, Money discountAmount,
                                Money serviceChargeAmount, List<SegmentDetails> segmentDetails) {}

    /** Legacy {@code OfferPropertiesDto}; {@code credentialName} is never sent. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Properties(String supplierName, String refundableInfo, boolean multiCarrier, Boolean refundable,
                             Boolean withBaggage, Integer supplierType, boolean sponsored,
                             @JsonIgnore String credentialName) {

        public static final Properties NONE = new Properties(null, null, false, null, null, null, false, null);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Tax(String code, Money amount) {}

    /** Legacy {@code ReissuePassengerPricingDto}: what the change costs one passenger type, all of them together. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaxPricing(String typeCode, int numberOfPassengers, Money additionalTotalBaseAmount,
                             Money additionalTotalTaxesAndFeesAmount, Money supplierPenalty, Money changeFee,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Money markup, List<Tax> taxesAndFees) {

        public PaxPricing with(Money base, Money changeFeeValue, Money markupValue) {
            return new PaxPricing(typeCode, numberOfPassengers, base, additionalTotalTaxesAndFeesAmount,
                    supplierPenalty, changeFeeValue, markupValue, taxesAndFees);
        }
    }

    /** Legacy {@code ReissuePricingDto}: the price of the change. {@code markup} is never shown to the agent. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Pricing(Money additionalTotalBaseAmount, Money additionalTotalTaxesAndFeesAmount,
                          Money supplierPenalty, Money changeFee,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Money markup, Money totalPayable,
                          List<PaxPricing> passengerFareBreakdowns) {

        public Pricing with(Money base, Money changeFeeValue, Money markupValue, Money total, List<PaxPricing> rows) {
            return new Pricing(base, additionalTotalTaxesAndFeesAmount, supplierPenalty, changeFeeValue, markupValue,
                    total, rows);
        }
    }

    /** Legacy {@code ReissueSupplierPricesDto}: the supplier's own figures, a record only. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SupplierPrices(Double currencyRate, PriceDetails priceDetails,
                                 List<PassengerFare> passengerFareBreakdowns, Pricing reissuePricing) {}

    /** Legacy {@code ReissueFareMetadataDto}: the real base and markup, signed. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FareMeta(BigDecimal baseAmount, BigDecimal markup, List<PaxFareMeta> passengers) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaxFareMeta(String typeCode, BigDecimal baseAmount, BigDecimal markup) {}

    /** Legacy {@code ReissueOfferMetadataDto} ({@code metadataType} "2"): the supplier state the browser returns. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Metadata(String responseId, String offerId,
                           @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean repriceRequired,
                           @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean fareConfirmRequired,
                           SupplierPrices supplierPrices, FareMeta fare,
                           @JsonInclude(JsonInclude.Include.NON_DEFAULT) long expiresAt, String signature,
                           String metadataType) {

        public static final String TYPE = "2";

        public Metadata signed(FareMeta fareValue, long expiresAtValue, String signatureValue) {
            return new Metadata(responseId, offerId, repriceRequired, fareConfirmRequired, supplierPrices, fareValue,
                    expiresAtValue, signatureValue, TYPE);
        }

        public Metadata withState(String responseIdValue, String offerIdValue) {
            return new Metadata(responseIdValue, offerIdValue, repriceRequired, fareConfirmRequired, supplierPrices,
                    fare, expiresAt, signature, TYPE);
        }
    }

    /** Legacy {@code ReissueOfferDto}: a v2 offer plus the price of the change. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Offer(List<String> journeyReferenceIds, List<PassengerFare> passengerFareBreakdowns,
                        PriceDetails priceDetails, Properties properties,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Metadata metadata, Pricing reissuePricing) {

        public Offer withPricing(Pricing value) {
            return new Offer(journeyReferenceIds, passengerFareBreakdowns, priceDetails, properties, metadata, value);
        }

        public Offer withMetadata(Metadata value) {
            return new Offer(journeyReferenceIds, passengerFareBreakdowns, priceDetails, properties, value,
                    reissuePricing);
        }
    }

    /** Legacy {@code ReissueOfferGraphDto}; @param tripType OneWay, RoundTrip, MultiCity or "" */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Graph(Map<String, Segment> segments, Map<String, Journey> journeys,
                        Map<String, PriceClass> priceClasses, Map<String, Baggage> baggageDetails,
                        Map<String, Offer> offers, String tripType) {

        public Graph withOffers(Map<String, Offer> value) {
            return new Graph(segments, journeys, priceClasses, baggageDetails, value, tripType);
        }

        public Graph withJourneys(Map<String, Journey> value) {
            return new Graph(segments, value, priceClasses, baggageDetails, offers, tripType);
        }

        public Graph withTripType(String value) {
            return new Graph(segments, journeys, priceClasses, baggageDetails, offers, value);
        }

        public Graph withSegments(Map<String, Segment> value) {
            return new Graph(value, journeys, priceClasses, baggageDetails, offers, tripType);
        }
    }

    /** Legacy {@code SearchContextDto} as reissue fills it. */
    public record SearchContext(@JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> notices) {}

    /** Legacy {@code ReissueOffersResponseDto}: the search answer. */
    public record SearchResponse(Map<String, Segment> segments, Map<String, Journey> journeys,
                                 Map<String, PriceClass> priceClasses, Map<String, Baggage> baggageDetails,
                                 Map<String, Offer> offers, String tripType, Long sessionTimeLimitSeconds,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) SearchContext context) {

        public static SearchResponse of(Graph graph, Long sessionTimeLimitSeconds, SearchContext context) {
            return new SearchResponse(graph.segments(), graph.journeys(), graph.priceClasses(),
                    graph.baggageDetails(), graph.offers(), graph.tripType(), sessionTimeLimitSeconds, context);
        }
    }
}
