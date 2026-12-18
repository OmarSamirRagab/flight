package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.FareConfirmationService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationOffer;
import com.odeysys.portal.booking.dto.FareConfirmationPriceDetails;
import com.odeysys.portal.booking.dto.FareConfirmationRequest;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.flight.service.FlightLookupService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FareConfirmationPortalServiceTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private FareConfirmationService confirmationService;
    private FareConfirmationPortalService service;

    @BeforeEach
    void setUp() {
        confirmationService = mock(FareConfirmationService.class);
        FlightLookupService lookups = mock(FlightLookupService.class);
        when(lookups.airportNames(any())).thenReturn(Map.of());
        when(lookups.airlineNames(any())).thenReturn(Map.of());
        service = new FareConfirmationPortalService(confirmationService, new SearchResponseMapper(jsonMapper, lookups),
                true);
    }

    private static PortalSessionUser user(int roundUpStatus) {
        return PortalSessionUser.builder().userId(5).agentId("10").branchId("3").agencyCode("AGN1")
                .agencyCurrency("EGP").countryId("4").bookingFrom(1).actualDecimalCount(2)
                .roundUpStatus(roundUpStatus).products(List.of(new PortalSessionUser.Product(1, "FLIGHT"))).build();
    }

    private static FareConfirmationRequest request(String offerId, String onFlyMarkup) {
        Map<String, FareConfirmationOffer> offers = new LinkedHashMap<>();
        offers.put(offerId, new FareConfirmationOffer(new FareConfirmationPriceDetails(
                onFlyMarkup == null ? null : new Money(new BigDecimal(onFlyMarkup), "EGP"))));
        return new FareConfirmationRequest(offers);
    }

    /** Displayed total = sellingPrice + agencyMarkup - discount. */
    private static FlightOffer offer(String sellingPrice, String discount) {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusHours(2), null, null, 120,
                "MS", "1", "MS", "1", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer.Journey journey = new FlightOffer.Journey("CAI", "JED", 0, "Economy", "MS", List.of(segment),
                new FlightOffer.JourneyFare(null, null, null, List.of()));
        return new FlightOffer("EgyptAirEgy", 0, 42, null, List.of(journey),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, new BigDecimal("80"), new BigDecimal("20"))),
                new FlightOffer.Price(new BigDecimal("80"), new BigDecimal("20"), new BigDecimal("100"), "EGP",
                        BigDecimal.TEN, "USD", BigDecimal.TEN), null, null, false, true,
                new SupplierOfferState("ndc", "EgyptAir", "EGY", "r", "o", List.of("J1")),
                new FlightOffer.Pricing(Map.of(), BigDecimal.ZERO, new BigDecimal(discount), BigDecimal.ZERO,
                        new BigDecimal(sellingPrice), BigDecimal.ONE, null));
    }

    private void confirmed(TripType tripType, FlightOffer stored, FlightOffer confirmed, String agentMarkup) {
        FlightSearchQuery query = new FlightSearchQuery(tripType, List.of(
                new FlightSearchQuery.Leg("CAI", "JED", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
        ConfirmedFlight flight = new ConfirmedFlight(5, "AGN1", tripType, false, "r", new BigDecimal(agentMarkup),
                query, confirmed, "fc", "o2", ConfirmedOfferFlags.NONE, false, Instant.now());
        when(confirmationService.confirm(any(), eq("OFF"), any()))
                .thenReturn(new FareConfirmationService.Outcome("tok", flight, stored));
    }

    @Test
    void onlyTheOneOfferKeyIsAcceptedElseFc001() {
        assertThat(FareConfirmationPortalService.offerId(request("OFF", null))).isEqualTo("OFF");
        Map<String, FareConfirmationOffer> two = new LinkedHashMap<>();
        two.put("A", null);
        two.put("B", null);
        for (FareConfirmationRequest bad : List.of(new FareConfirmationRequest(two), new FareConfirmationRequest(null),
                new FareConfirmationRequest(Map.of()))) {
            assertThatThrownBy(() -> FareConfirmationPortalService.offerId(bad))
                    .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(409);
                        assertThat(e.getTypeCode()).isEqualTo("FC-001");
                        assertThat(e.getMessage())
                                .isEqualTo("Sorry, the selected flight is no longer available for booking.");
                    });
        }
        assertThatThrownBy(() -> FareConfirmationPortalService.offerId(null))
                .isInstanceOf(LegacyErrorModelException.class);
    }

    @Test
    void onFlyMarkupIsClampedAtZero() {
        assertThat(FareConfirmationPortalService.agentMarkup(request("OFF", "25.5").offers().get("OFF")))
                .isEqualByComparingTo("25.5");
        assertThat(FareConfirmationPortalService.agentMarkup(request("OFF", "-3").offers().get("OFF")))
                .isEqualByComparingTo("0");
        assertThat(FareConfirmationPortalService.agentMarkup(request("OFF", null).offers().get("OFF")))
                .isEqualByComparingTo("0");
        assertThat(FareConfirmationPortalService.agentMarkup(null)).isEqualByComparingTo("0");
    }

    @Test
    void roundingFollowsLegacyPerTripType() {
        // Round-up agencies: CEILING to a whole unit for every trip type.
        assertThat(FareConfirmationPortalService.price(100.01, "EGP", TripType.ONE_WAY, 0, 2).amount())
                .isEqualByComparingTo("101");
        assertThat(FareConfirmationPortalService.price(100.01, "EGP", TripType.ROUND_TRIP, 0, 2).amount())
                .isEqualByComparingTo("101");
        // Others: one way / multi-city CEILING to the decimals, round trip HALF_UP.
        assertThat(FareConfirmationPortalService.price(100.001, "EGP", TripType.ONE_WAY, 1, 2).amount())
                .isEqualByComparingTo("100.01");
        assertThat(FareConfirmationPortalService.price(100.001, "EGP", TripType.MULTI_CITY, 1, 2).amount())
                .isEqualByComparingTo("100.01");
        assertThat(FareConfirmationPortalService.price(100.001, "EGP", TripType.ROUND_TRIP, 1, 2).amount())
                .isEqualByComparingTo("100.00");
        assertThat(FareConfirmationPortalService.price(100.005, "EGP", TripType.ROUND_TRIP, 1, 2).amount())
                .isEqualByComparingTo("100.01");
    }

    @Test
    void fareStatusComparesNewWithOld() {
        assertThat(FareConfirmationPortalService.fareStatus(BigDecimal.ONE, BigDecimal.TEN)).isZero();
        assertThat(FareConfirmationPortalService.fareStatus(BigDecimal.TEN, BigDecimal.ONE)).isEqualTo(1);
        assertThat(FareConfirmationPortalService.fareStatus(new BigDecimal("1.0"), BigDecimal.ONE)).isEqualTo(2);
    }

    @Test
    void unchangedPriceHasNoFlight() {
        FlightOffer offer = offer("110", "5");
        confirmed(TripType.ONE_WAY, offer, offer, "4");

        FareConfirmationResponse response = service.confirm(user(0), request("OFF", "4"));

        // 110 + 1 + 4 - 5
        assertThat(response.oldPrice()).isEqualTo(new Money(new BigDecimal("110"), "EGP"));
        assertThat(response.currentPrice()).isEqualTo(response.oldPrice());
        assertThat(response.fareStatus()).isEqualTo(2);
        assertThat(response.flight()).isNull();
        assertThat(response.flightToken()).isEqualTo("tok");
        assertThat(jsonMapper.writeValueAsString(response)).isEqualTo(
                "{\"oldPrice\":{\"amount\":110,\"currency\":\"EGP\"},\"currentPrice\":{\"amount\":110,"
                        + "\"currency\":\"EGP\"},\"fareStatus\":2,\"flightToken\":\"tok\"}");
        verify(confirmationService).confirm(any(), eq("OFF"), eq(new BigDecimal("4")));
    }

    @Test
    void changedPriceReturnsTheConfirmedOfferUnderANewId() {
        confirmed(TripType.ONE_WAY, offer("110", "5"), offer("130.25", "5"), "4");

        FareConfirmationResponse response = service.confirm(user(1), request("OFF", "4"));

        assertThat(response.oldPrice().amount()).isEqualByComparingTo("110.00");
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("130.25");
        assertThat(response.fareStatus()).isZero();
        OffersResponse flight = response.flight();
        assertThat(flight.offers()).hasSize(1).doesNotContainKey("OFF");
        assertThat(flight.tripType()).isEqualTo("OneWay");
        var priceDetails = flight.offers().values().iterator().next().priceDetails();
        assertThat(priceDetails.onFlyMarkupAmount().amount()).isEqualByComparingTo("4");
        // selling 130.25 + agency 1 + agent 4 - discount 5
        assertThat(priceDetails.totalOfferAmount().amount()).isEqualByComparingTo("130.25");
    }

    @Test
    void lowerPriceIsDown() {
        confirmed(TripType.ROUND_TRIP, offer("110", "5"), offer("90", "5"), "0");
        assertThat(service.confirm(user(0), request("OFF", null)).fareStatus()).isEqualTo(1);
    }

    @Test
    void notAvailableBecomesFc001() {
        when(confirmationService.confirm(any(), any(), any()))
                .thenThrow(new FareConfirmationService.OfferNotAvailableException("NDC 409 secret supplier detail"));
        assertThatThrownBy(() -> service.confirm(user(0), request("OFF", null)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getTypeCode()).isEqualTo("FC-001");
                    assertThat(e.getMessage()).doesNotContain("secret");
                });
    }

    @Test
    void disabledAndNoFlightProductAreRefusedBeforeAnyLookup() {
        FareConfirmationPortalService disabled = new FareConfirmationPortalService(confirmationService,
                mock(SearchResponseMapper.class), false);
        assertThatThrownBy(() -> disabled.confirm(user(0), request("OFF", null)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        PortalSessionUser noFlights = PortalSessionUser.builder().userId(5).agencyCode("AGN1").products(List.of())
                .build();
        assertThatThrownBy(() -> service.confirm(noFlights, request("OFF", null)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verifyNoInteractions(confirmationService);
    }

    @Test
    void releaseNeedsATokenAndPassesTheOwner() {
        assertThatThrownBy(() -> service.release(user(0), " "))
                .isInstanceOfSatisfying(LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.release(user(0), null)).isInstanceOf(LegacyApiException.class);
        service.release(user(0), "tok");
        verify(confirmationService).release("tok", "AGN1", 5);
    }
}
