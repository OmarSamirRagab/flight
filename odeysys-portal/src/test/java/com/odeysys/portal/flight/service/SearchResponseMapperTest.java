package com.odeysys.portal.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.portal.flight.dto.GroupedJourneys;
import com.odeysys.portal.flight.dto.GroupedOffers;
import com.odeysys.portal.flight.dto.SearchResponse;
import com.odeysys.portal.flight.repository.FlightLookupRepository.AirportName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchResponseMapperTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private SearchResponseMapper mapper;

    @BeforeEach
    void setUp() {
        FlightLookupService lookups = mock(FlightLookupService.class);
        when(lookups.airportNames(any())).thenReturn(Map.of(
                "CAI", new AirportName("Cairo Intl", "Cairo")));
        when(lookups.airlineNames(any())).thenReturn(Map.of("MS", "EgyptAir"));
        mapper = new SearchResponseMapper(jsonMapper, lookups);
    }

    private static FlightOffer.Journey journey(String from, String to, LocalDateTime departure, String flight,
                                               int minutes) {
        FlightOffer.Segment segment = new FlightOffer.Segment(from, to, departure, departure.plusMinutes(minutes),
                "2", null, minutes, "MS", flight, "MS", flight, "320", new FlightOffer.SegmentFare("Y", "K", "SAVER"));
        return new FlightOffer.Journey(from, to, 0, "Economy", "MS", List.of(segment),
                new FlightOffer.JourneyFare("SAVER", "Published Fare", List.of("rule"),
                        List.of(new FlightOffer.Baggage(PaxType.ADT, "2PC", ""))));
    }

    private static FlightOffer offer(String total, List<FlightOffer.Journey> journeys) {
        return new FlightOffer("EgyptAirEgy", 0, 42, "Non-Refundable", journeys,
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, new BigDecimal("1000.123"), new BigDecimal("234.5"))),
                new FlightOffer.Price(new BigDecimal("1000.123"), new BigDecimal("234.5"), new BigDecimal(total), "EGP",
                        BigDecimal.TEN, "USD", BigDecimal.ONE),
                new FlightOffer.Penalty(new BigDecimal("100"), true, ""), null, false, true,
                new SupplierOfferState("ndc", "EgyptAir", "EGY", "r", "o", List.of("J1")), null);
    }

    @Test
    void writesLegacyShapeWithoutMetadata() {
        Map<String, FlightOffer> offers = new LinkedHashMap<>();
        offers.put("o1", offer("1234.561", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 8, 0), "910", 240))));

        JsonNode json = jsonMapper.valueToTree(mapper.map(offers, TripType.ONE_WAY, 1, 2));

        assertThat(fieldNames(json)).containsExactly("searchOffers", "groupedOffers", "bestPriceOffers", "context",
                "roundUpStatus");
        JsonNode searchOffers = json.get("searchOffers");
        assertThat(fieldNames(searchOffers)).containsExactly("segments", "journeys", "priceClasses",
                "baggageDetails", "offers", "tripType");
        assertThat(searchOffers.get("tripType").asString()).isEqualTo("OneWay");

        JsonNode offer = searchOffers.get("offers").get("o1");
        assertThat(fieldNames(offer)).containsExactly("journeyReferenceIds", "passengerFareBreakdowns",
                "priceDetails", "properties");
        JsonNode price = offer.get("priceDetails");
        assertThat(price.get("totalOfferAmount").get("amount").decimalValue()).isEqualByComparingTo("1234.56");
        assertThat(price.get("totalOfferAmountRoundedUp").get("amount").decimalValue()).isEqualByComparingTo("1235");
        assertThat(price.get("totalBaseAmount").get("amount").decimalValue().scale()).isEqualTo(2);
        assertThat(price.has("bundleServiceChargeAmount")).isFalse();
        assertThat(price.has("includedServices")).isFalse();
        assertThat(price.get("onFlyMarkupAmount").get("amount").decimalValue()).isEqualByComparingTo("0");

        JsonNode pax = offer.get("passengerFareBreakdowns").get(0);
        assertThat(pax.get("typeCode").asString()).isEqualTo("ADT");
        assertThat(pax.get("changeFees").get("code").asString()).isEqualTo("ChangeFee%");
        assertThat(pax.has("cancelFees")).isFalse();
        String segmentId = pax.get("segmentDetails").get(0).get("segmentReferenceId").asString();
        JsonNode segment = searchOffers.get("segments").get(segmentId);
        assertThat(segment.get("departureDateTime").asString()).isEqualTo("2027-01-10T08:00:00");
        assertThat(segment.get("origin").get("airportName").asString()).isEqualTo("Cairo Intl");
        assertThat(segment.get("origin").has("countryName")).isFalse();
        assertThat(segment.get("marketingCarrier").get("name").asString()).isEqualTo("EgyptAir");
        assertThat(segment.get("operatingCarrier").has("flightNumber")).isFalse();

        String baggageId = pax.get("segmentDetails").get(0).get("baggageDetailsReferenceId").asString();
        JsonNode baggage = searchOffers.get("baggageDetails").get(baggageId);
        assertThat(baggage.get("carryOnBaggage").isNull()).isTrue();
        assertThat(baggage.get("checkInBaggage").asString()).isEqualTo("2PC");

        JsonNode properties = offer.get("properties");
        assertThat(properties.get("refundable").asBoolean()).isFalse();
        assertThat(properties.has("umrahSupported")).isFalse();
        assertThat(properties.has("refundability")).isFalse();

        assertThat(json.get("context").get("projectName").asString()).isEqualTo("Wonder Travel");
        assertThat(json.get("context").has("cabinClassMessage")).isFalse();
        assertThat(json.get("roundUpStatus").asBoolean()).isFalse();
    }

    @Test
    void pricedOfferShowsLegacyPriceBreakdown() {
        FlightOffer net = offer("1234.5", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 8, 0), "910", 240)));
        FlightOffer priced = net.withPricing(new FlightOffer.Pricing(
                Map.of(PaxType.ADT, new FlightOffer.PaxCharges(new BigDecimal("50"), new BigDecimal("20"),
                        new BigDecimal("5"))),
                new BigDecimal("50"), new BigDecimal("20"), new BigDecimal("5"), new BigDecimal("1289.5"),
                new BigDecimal("30"), new FlightOffer.DiscountOffer(77, "/img.png", "Deal")));

        JsonNode offer = jsonMapper.valueToTree(mapper.map(Map.of("o1", priced), TripType.ONE_WAY, 1, 2))
                .get("searchOffers").get("offers").get("o1");

        JsonNode price = offer.get("priceDetails");
        // base 1000.123 + markup 50 + agency markup 30
        assertThat(price.get("totalBaseAmount").get("amount").decimalValue()).isEqualByComparingTo("1080.12");
        assertThat(price.get("discountAmount").get("amount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(price.get("serviceChargeAmount").get("amount").decimalValue()).isEqualByComparingTo("5.00");
        // selling 1289.5 + agency 30 - discount 20
        assertThat(price.get("totalOfferAmount").get("amount").decimalValue()).isEqualByComparingTo("1299.50");
        assertThat(price.get("discountOffer").get("id").asInt()).isEqualTo(77);
        JsonNode pax = offer.get("passengerFareBreakdowns").get(0);
        // 1000.123 + 50 + all of the agency markup (1 of 1 passenger)
        assertThat(pax.get("totalBaseAmount").get("amount").decimalValue()).isEqualByComparingTo("1080.12");
        assertThat(pax.get("totalBaseWithDiscountAmount").get("amount").decimalValue()).isEqualByComparingTo("1060.12");
    }

    @Test
    void roundUpAgencyGetsWholeUnits() {
        Map<String, FlightOffer> offers = Map.of("o1",
                offer("1234.01", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 8, 0), "910", 240))));
        SearchResponse response = mapper.map(offers, TripType.ONE_WAY, 0, 0);
        BigDecimal amount = response.searchOffers().offers().get("o1").priceDetails().totalOfferAmount().amount();
        assertThat(amount).isEqualByComparingTo("1235");
        assertThat(response.roundUpStatus()).isTrue();
    }

    @Test
    void groupsSamePriceAndCarrierAndBucketsByDeparture() {
        Map<String, FlightOffer> offers = new LinkedHashMap<>();
        offers.put("a", offer("500", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 8, 0), "910", 300))));
        offers.put("b", offer("500", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 20, 0), "912", 240))));
        offers.put("c", offer("600", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 2, 0), "914", 240))));

        SearchResponse response = mapper.map(offers, TripType.ONE_WAY, 1, 2);

        // "b" is shorter but becomes primary only once a group has alternatives (legacy rule).
        assertThat(response.groupedOffers()).containsOnlyKeys("a", "c");
        assertThat(((GroupedOffers) response.groupedOffers().get("a")).offers()).containsExactly("b");
        assertThat(response.bestPriceOffers()).containsOnlyKeys("00:00-05:59", "06:00-11:59", "12:00-17:59",
                "18:00-23:59");
        assertThat(response.bestPriceOffers().get("06:00-11:59").get("MS").offers()).containsExactly("a");
        assertThat(response.bestPriceOffers().get("18:00-23:59").get("MS").airlineName()).isEqualTo("EgyptAir");
        assertThat(response.bestPriceOffers().get("12:00-17:59")).isEmpty();
    }

    @Test
    void roundTripGroupsAlternativesByJourney() {
        LocalDateTime out = LocalDateTime.of(2027, 1, 10, 8, 0);
        LocalDateTime back = LocalDateTime.of(2027, 1, 20, 8, 0);
        Map<String, FlightOffer> offers = new LinkedHashMap<>();
        offers.put("a", offer("500", List.of(journey("CAI", "DXB", out, "910", 240), journey("DXB", "CAI", back, "911", 240))));
        offers.put("b", offer("500", List.of(journey("CAI", "DXB", out, "910", 240), journey("DXB", "CAI", back, "913", 240))));
        offers.put("c", offer("700", List.of(journey("CAI", "DXB", out, "920", 240), journey("DXB", "CAI", back, "921", 240))));

        SearchResponse response = mapper.map(offers, TripType.ROUND_TRIP, 1, 2);

        assertThat(response.searchOffers().tripType()).isEqualTo("RoundTrip");
        assertThat(response.context().projectName()).isEqualTo("Wonder Travel Fare");
        assertThat(response.groupedOffers().get("c")).isNull();
        GroupedJourneys grouped = (GroupedJourneys) response.groupedOffers().get("a");
        assertThat(grouped.onwardJourneys()).hasSize(1);
        assertThat(grouped.returnJourneys()).hasSize(1);
        // Offers a and b share the onward segment: one segment entry, referenced twice.
        List<String> onwardA = new ArrayList<>(response.searchOffers().offers().get("a").journeyReferenceIds());
        List<String> onwardB = new ArrayList<>(response.searchOffers().offers().get("b").journeyReferenceIds());
        assertThat(onwardA.getFirst()).isEqualTo(onwardB.getFirst());
        assertThat(onwardA.getLast()).isNotEqualTo(onwardB.getLast());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    @Test
    void sponsoredOfferIsFlaggedInItsProperties() {
        Map<String, FlightOffer> offers = new LinkedHashMap<>();
        offers.put("o1", offer("1000", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 8, 0), "910", 240))));
        offers.put("o2", offer("1100", List.of(journey("CAI", "DXB", LocalDateTime.of(2027, 1, 10, 9, 0), "912", 240))));

        JsonNode json = jsonMapper.valueToTree(mapper.map(offers, TripType.ONE_WAY, 1, 2, "o2"))
                .get("searchOffers").get("offers");

        assertThat(json.get("o1").get("properties").get("sponsored").asBoolean()).isFalse();
        assertThat(json.get("o2").get("properties").get("sponsored").asBoolean()).isTrue();
        JsonNode plain = jsonMapper.valueToTree(mapper.map(offers, TripType.ONE_WAY, 1, 2))
                .get("searchOffers").get("offers");
        assertThat(plain.get("o2").get("properties").get("sponsored").asBoolean()).isFalse();
    }
}
