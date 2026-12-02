package com.odeysys.portal.flight.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Wire format of {@code /Booking2/flight-search/*}, field for field and in the same order as legacy
 * {@code com.tt.v2.model.flightSearch.*} (request) and {@code com.tt.v2.booking.dto.search / dto.base} (response).
 * Offers carry no {@code metadata}: the supplier state stays on the server.
 */
public final class FlightSearchDtos {

    private FlightSearchDtos() {
    }

    // ---- request (legacy FlightSearchRequestDTO) ----

    /** @param tripType {@code OneWay}, {@code RoundTrip} or {@code MultiCity}; counts are strings as in legacy */
    public record SearchRequest(OrganizationSelection entity, String tripType, String noOfAdults,
                                String noOfChildren, String noOfInfants, Filters filters, List<Route> routes) {
    }

    public record OrganizationSelection(String selectedBranch, String selectedAgency, String selectedAgent) {
    }

    /** Accepted for compatibility; legacy did not apply them to NDC suppliers either (see README). */
    public record Filters(@JsonProperty("isNearByAirport") boolean isNearByAirport,
                          @JsonProperty("isBaggageFareOnly") boolean isBaggageFareOnly,
                          @JsonProperty("isUpSelling") boolean isUpSelling,
                          @JsonProperty("isNonStop") boolean isNonStop,
                          @JsonProperty("isExcludeLcc") boolean isExcludeLcc,
                          String allianceAirline,
                          @JsonProperty("preferAirlines") List<PreferredAirline> preferredAirline) {
    }

    public record PreferredAirline(String airlineCode, String airlineName) {
    }

    /** @param dateOfJourney {@code dd-MM-yyyy}; @param cabinClass legacy code {@code 1}..{@code 4} */
    public record Route(List<Airport> origins, Airport destination, String dateOfJourney, String cabinClass,
                        List<String> rbd) {
    }

    public record Airport(String airportCode) {
    }

    // ---- lookups ----

    /** Legacy {@code FlightWidgetAirport}. */
    public record FlightWidgetAirport(Integer id, String name, String iataCode, String displayName, String cityName,
                                      String countryName) {
    }

    /** Legacy {@code PreferAirlineDto}. */
    public record PreferAirline(String airlineCode, String airlineName) {
    }

    // ---- branded fares (legacy UpsellingRequestDto / UpsellingResponseDto) ----

    /** Only the offer id (the key of {@code selectedOffer.offers}) is used; the rest is the browser's copy. */
    public record UpsellingRequest(SelectedOffer selectedOffer, UpsellingFilters filters) {
    }

    public record SelectedOffer(Map<String, Object> offers) {
    }

    public record UpsellingFilters(@JsonProperty("isBaggageFareOnly") boolean isBaggageFareOnly) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UpsellingResponse(boolean upsellingSupported, OffersResponse upsellingOffers) {
    }

    // ---- response (legacy SearchResponseDto) ----

    public record SearchResponse(OffersResponse searchOffers, Map<String, Object> groupedOffers,
                                 Map<String, Map<String, AirlineOffers>> bestPriceOffers, SearchContext context,
                                 boolean roundUpStatus) {
    }

    /** Legacy {@code FlightSearchResponseDto}; {@code tripType} is the label ({@code OneWay}, ...). */
    public record OffersResponse(Map<String, SegmentType> segments, Map<String, JourneyType> journeys,
                                 Map<String, PriceClassType> priceClasses,
                                 Map<String, BaggageDetailsType> baggageDetails, Map<String, OfferType> offers,
                                 String tripType) {
    }

    public record SearchContext(@JsonInclude(JsonInclude.Include.NON_EMPTY) String cabinClassMessage,
                                String projectName, String timeLogs) {
    }

    public record AirlineOffers(String airlineName, List<String> offers) {
    }

    /** One-way and multi-city groups: alternatives of the primary offer. */
    public record GroupedOffers(List<String> offers) {
    }

    /** Round-trip groups: alternatives by onward and by return journey. */
    public record GroupedJourneys(Map<String, List<String>> onwardJourneys, Map<String, List<String>> returnJourneys) {
    }

    public record SegmentType(AirportType origin, AirportType destination, String departureDateTime,
                              String arrivalDateTime, String departureTerminal, String arrivalTerminal,
                              int flightTimeInMinutes, CarrierType operatingCarrier, CarrierType marketingCarrier,
                              CarrierType platingCarrier, String equipment, Integer availableSeats) {
    }

    public record AirportType(String airportCode, String airportName, String cityName,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String countryName) {
    }

    public record CarrierType(String code, String name,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String flightNumber) {
    }

    public record JourneyType(String origin, String destination, int numberOfStops,
                              Collection<String> segmentReferenceIds, String cabinClass) {
    }

    public record PriceClassType(String priceClassName, String fareType, String serviceClass,
                                 List<String> rulesAndPenalties) {
    }

    public record BaggageDetailsType(String carryOnBaggage, String checkInBaggage) {
    }

    /** {@code metadata} is never written (legacy omitted it when null). */
    public record OfferType(Collection<String> journeyReferenceIds,
                            Collection<PassengerFareBreakdown> passengerFareBreakdowns, PriceDetailsType priceDetails,
                            OfferProperties properties) {
    }

    public record PassengerFareBreakdown(String typeCode, int numberOfPassengers, Money totalTaxesAndFeesAmount,
                                         Money totalBaseAmount, Money totalBaseWithDiscountAmount,
                                         Money discountAmount, Money serviceChargeAmount,
                                         @JsonInclude(JsonInclude.Include.NON_NULL) TaxType changeFees,
                                         @JsonInclude(JsonInclude.Include.NON_NULL) TaxType cancelFees,
                                         Collection<SegmentDetailsType> segmentDetails) {
    }

    public record SegmentDetailsType(String segmentReferenceId, String priceClassReferenceId,
                                     String baggageDetailsReferenceId, String cabinClass, String rbd) {
    }

    public record PriceDetailsType(Money totalTaxAndFeesAmount, Money totalBaseAmount, Money discountAmount,
                                   Money serviceChargeAmount, Money totalWithoutRuleEngineAmount,
                                   Money totalWithDiscountAmount, Money totalWithServiceChargeAmount,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Money bundleServiceChargeAmount,
                                   Money totalOfferAmount, Money totalOfferAmountRoundedUp,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Money onFlyMarkupAmount,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) Object discountOffer,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Object> includedServices) {
    }

    public record OfferProperties(String supplierName, String refundableInfo, boolean multiCarrier,
                                  @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean umrahSupported,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) String refundability,
                                  Boolean refundable, Boolean withBaggage, Integer supplierType, boolean sponsored) {
    }

    public record Money(BigDecimal amount, String currency) {
    }

    /** Legacy {@code DiscountOfferDto}. */
    public record DiscountOffer(Integer id, String imagePath, String description) {
    }

    public record TaxType(String code, Money amount) {
    }
}
