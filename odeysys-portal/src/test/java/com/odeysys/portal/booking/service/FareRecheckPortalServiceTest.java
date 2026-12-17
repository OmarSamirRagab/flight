package com.odeysys.portal.booking.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.FareRecheckService;
import com.odeysys.common.flight.service.PassengerDetailsService;
import com.odeysys.common.flight.service.PaxFareRuleService;
import com.odeysys.common.flight.service.QuoteSigner;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRecheckRequest;
import com.odeysys.portal.booking.dto.FareRecheckResponse;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.booking.dto.PassengerName;
import com.odeysys.portal.financial.service.FinancialService;
import com.odeysys.portal.flight.service.FlightLookupService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FareRecheckPortalServiceTest {

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private final QuoteSigner signer = new QuoteSigner("secret", Duration.ofMinutes(20));
    private FlightTokenStore tokenStore;
    private FareRecheckService recheckService;
    private FareRecheckPortalService service;

    @BeforeEach
    void setUp() {
        tokenStore = mock(FlightTokenStore.class);
        recheckService = mock(FareRecheckService.class);
        FlightLookupService lookups = mock(FlightLookupService.class);
        when(lookups.airportNames(any())).thenReturn(Map.of());
        when(lookups.airlineNames(any())).thenReturn(Map.of());
        SearchResponseMapper mapper = new SearchResponseMapper(jsonMapper, lookups);
        PassengerDetailsPortalService passengerDetails = new PassengerDetailsPortalService(
                new ConfirmedFlightLoader(tokenStore), mock(PaxFareRuleService.class),
                mock(PassengerDetailsService.class), mock(FinancialService.class), mapper, true, 0);
        service = new FareRecheckPortalService(passengerDetails, recheckService,
                new SelectedExtrasService(signer, jsonMapper), mapper);
    }

    private static PortalSessionUser user(int roundUpStatus) {
        return PortalSessionUser.builder().userId(5).agentId("10").branchId("3").agencyCode("AGN1")
                .agencyCurrency("EGP").countryId("4").bookingFrom(1).actualDecimalCount(2)
                .roundUpStatus(roundUpStatus).products(List.of(new PortalSessionUser.Product(1, "FLIGHT"))).build();
    }

    /** Displayed total = sellingPrice + agencyMarkup (1) - discount. */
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

    private static ConfirmedFlight flight(TripType tripType, FlightOffer offer, String agentMarkup) {
        FlightSearchQuery query = new FlightSearchQuery(tripType, List.of(
                new FlightSearchQuery.Leg("CAI", "JED", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
        return new ConfirmedFlight(5, "AGN1", tripType, false, "r", new BigDecimal(agentMarkup), query, offer, "fc",
                "o2", ConfirmedOfferFlags.NONE, false, Instant.now());
    }

    /** The token holds {@code stored}; the recheck re-prices it to {@code repriced}. */
    private void stored(ConfirmedFlight stored, FlightOffer repriced) {
        when(tokenStore.find("TOK", "AGN1", 5)).thenReturn(Optional.of(stored));
        when(recheckService.recheck(any(), eq("TOK"), eq(stored), any(), any())).thenAnswer(call ->
                new FareRecheckService.Outcome(stored, stored.withOffer(repriced), call.getArgument(3), false));
    }

    private static FareRecheckRequest request() {
        // The browser's flightServiceQuote prices must not count.
        Object quote = Map.of("currency", "EGP", "flightServiceQuote", Map.of("bundles", Map.of("onwardJourney",
                List.of(Map.of("price", Map.of("amount", 9999, "currency", "EGP"))))));
        return new FareRecheckRequest(List.of(new PassengerData(1, 1, 0, new PassengerName("John", "Doe"), true,
                "1990-05-01", "j@x", null, null, "EG", null, null, null, null, quote)));
    }

    @Test
    void nothingChangedIsEqualWithoutFlightAndIgnoresClientPrices() {
        FlightOffer offer = offer("100", "0");
        stored(flight(TripType.ONE_WAY, offer, "5"), offer);

        FareRecheckResponse response = service.recheck(user(1), " TOK ", request(), FareRecheckService.Mode.BOOK);

        assertThat(response.fareStatus()).isEqualTo(2);
        assertThat(response.oldPrice().amount()).isEqualByComparingTo("106"); // 100 + 1 agency + 5 agent
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("106");
        assertThat(response.oldPrice().currency()).isEqualTo("EGP");
        assertThat(response.flight()).isNull();
        assertThat(response.passengerFareCheckAncillaries()).isNull();
    }

    @Test
    void higherRulesPriceIsUpWithTheRepricedFlightKeepingTheAgentMarkup() {
        stored(flight(TripType.ONE_WAY, offer("100", "0"), "5"), offer("120", "0"));

        FareRecheckResponse response = service.recheck(user(1), "TOK", request(), FareRecheckService.Mode.HOLD);

        assertThat(response.fareStatus()).isZero();
        assertThat(response.oldPrice().amount()).isEqualByComparingTo("106");
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("126");
        assertThat(response.flight()).isNotNull();
        assertThat(response.flight().offers()).hasSize(1);
    }

    @Test
    void lowerRulesPriceIsDown() {
        stored(flight(TripType.ROUND_TRIP, offer("100", "0"), "0"), offer("100", "10"));

        FareRecheckResponse response = service.recheck(user(1), "TOK", request(), FareRecheckService.Mode.BOOK);

        assertThat(response.fareStatus()).isEqualTo(1);
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("91");
        assertThat(response.flight()).isNotNull();
    }

    @Test
    void roundingIsLegacyWithSsrOnTopOfFareConfirmationRounding() {
        // Round trip, agency rounds up: HALF_UP to 2 decimals first (100.00), then CEILING to a whole unit.
        assertThat(FareRecheckPortalService.priceWithExtras(100.004, 0, "EGP", TripType.ROUND_TRIP, 0, 2).amount())
                .isEqualByComparingTo("100");
        // One way: CEILING to 2 decimals (100.01), then CEILING to a whole unit.
        assertThat(FareRecheckPortalService.priceWithExtras(100.004, 0, "EGP", TripType.ONE_WAY, 0, 2).amount())
                .isEqualByComparingTo("101");
        assertThat(FareRecheckPortalService.priceWithExtras(100.004, 0, "EGP", TripType.MULTI_CITY, 1, 2).amount())
                .isEqualByComparingTo("100.01");
        assertThat(FareRecheckPortalService.priceWithExtras(100.005, 0, "EGP", TripType.ROUND_TRIP, 1, 2).amount())
                .isEqualByComparingTo("100.01");
        assertThat(FareRecheckPortalService.priceWithExtras(100.004, 0, "EGP", TripType.ROUND_TRIP, 1, 2).amount())
                .isEqualByComparingTo("100.00");
        assertThat(FareRecheckPortalService.priceWithExtras(100.004, 2.5, "EGP", TripType.ROUND_TRIP, 1, 2).amount())
                .isEqualByComparingTo("102.50");
    }

    @Test
    void aBlankTokenIsALegacyBadRequestBeforeAnythingElse() {
        assertThatThrownBy(() -> service.recheck(user(1), " ", request(), FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        verifyNoInteractions(recheckService, tokenStore);
    }

    @Test
    void aForeignOrMissingTokenIsGone() {
        when(tokenStore.find("TOK", "AGN1", 5)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.recheck(user(1), "TOK", request(), FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(410));
        verifyNoInteractions(recheckService);
    }

    @Test
    void aMissingPassengerListIsABadRequest() {
        FlightOffer offer = offer("100", "0");
        stored(flight(TripType.ONE_WAY, offer, "0"), offer);

        for (FareRecheckRequest bad : new FareRecheckRequest[]{null, new FareRecheckRequest(null)}) {
            assertThatThrownBy(() -> service.recheck(user(1), "TOK", bad, FareRecheckService.Mode.BOOK))
                    .isInstanceOfSatisfying(BadRequestException.class,
                            e -> assertThat(e.getMessage()).isEqualTo("Passenger List Cannot Be Null"));
        }
        verifyNoInteractions(recheckService);
    }

    @Test
    void theModeAndTheTrimmedTokenReachTheRecheck() {
        FlightOffer offer = offer("100", "0");
        ConfirmedFlight flight = flight(TripType.ONE_WAY, offer, "0");
        stored(flight, offer);

        service.recheck(user(1), " TOK ", request(), FareRecheckService.Mode.HOLD);

        verify(recheckService).recheck(any(), eq("TOK"), eq(flight), any(), eq(FareRecheckService.Mode.HOLD));
    }

    @Test
    void jsonHasTheLegacyFieldOrderAndOmitsTheFlightWhenEqual() {
        FlightOffer offer = offer("100", "0");
        stored(flight(TripType.ONE_WAY, offer, "0"), offer);

        String json = jsonMapper.writeValueAsString(service.recheck(user(1), "TOK", request(),
                FareRecheckService.Mode.BOOK));

        assertThat(json).isEqualTo("{\"oldPrice\":{\"amount\":101.00,\"currency\":\"EGP\"},"
                + "\"currentPrice\":{\"amount\":101.00,\"currency\":\"EGP\"},\"fareStatus\":2}");
    }

    /** A request with a bag of 20.5, signed the way the server signs a re-priced one. */
    private FareRecheckRequest requestWithBag(String amount) {
        ServiceQuote.BaggageMeta bag = new ServiceQuote.BaggageMeta(null, 0, null, "20.50", false, null, null, null,
                "Bag", "B20", "20 KG", 2, null, null, null, null, 1, 0, "CAI", "JED", true, "S1", 0, null);
        SelectedExtrasService.RepricedExtra signed = new SelectedExtrasService(signer, jsonMapper).repriced("TOK", "EGP",
                new SelectedExtras(List.of(new SelectedExtras.PassengerExtras("T1", PaxType.ADT, true, List.of(),
                        List.of(bag), List.of(), List.of())))).getFirst().ancillaries().getFirst();
        Map<String, Object> meta = Map.of("ssrCode", "B20", "amount", amount, "actualAmount", 2.0, "flightId", "S1",
                "isBaggagePerSegment", true, "origin", "CAI", "destination", "JED", "expiresAt", signed.expiresAt(),
                "signature", signed.signature());
        Object quote = Map.of("currency", "EGP", "flightServiceQuote", Map.of("baggage", Map.of("onwardJourney",
                Map.of("options", List.of(Map.of("baggagePrice", 20.5, "baggageMetaData", meta))))));
        return new FareRecheckRequest(List.of(new PassengerData(1, 1, 0, new PassengerName("John", "Doe"), true,
                "1990-05-01", "j@x", null, null, "EG", null, null, null, null, quote, "T1")));
    }

    @Test
    void signedExtrasAreAddedToBothPrices() {
        FlightOffer offer = offer("100", "0");
        stored(flight(TripType.ONE_WAY, offer, "5"), offer);

        FareRecheckResponse response = service.recheck(user(1), "TOK", requestWithBag("20.50"),
                FareRecheckService.Mode.BOOK);

        assertThat(response.oldPrice().amount()).isEqualByComparingTo("126.50");
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("126.50");
        assertThat(response.fareStatus()).isEqualTo(2);
        assertThat(service.recheck(user(0), "TOK", requestWithBag("20.50"), FareRecheckService.Mode.BOOK).oldPrice()
                .amount()).isEqualByComparingTo("127");
    }

    @Test
    void aChangedExtraPriceIsRefusedBeforeTheRecheck() {
        FlightOffer offer = offer("100", "0");
        stored(flight(TripType.ONE_WAY, offer, "5"), offer);
        assertThatThrownBy(() -> service.recheck(user(1), "TOK", requestWithBag("1.00"), FareRecheckService.Mode.BOOK))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        verify(recheckService, never()).recheck(any(), any(), any(), any(), any());
    }

    @Test
    void newSupplierPricesOfTheExtrasAreReturnedSigned() {
        FlightOffer offer = offer("100", "0");
        ConfirmedFlight stored = flight(TripType.ONE_WAY, offer, "5");
        when(tokenStore.find("TOK", "AGN1", 5)).thenReturn(Optional.of(stored));
        when(recheckService.recheck(any(), eq("TOK"), eq(stored), any(), any())).thenAnswer(call -> {
            SelectedExtras.PassengerExtras p = ((SelectedExtras) call.getArgument(3)).passengers().getFirst();
            return new FareRecheckService.Outcome(stored, stored, new SelectedExtras(List.of(
                    new SelectedExtras.PassengerExtras("T1", p.type(), true, List.of(),
                            List.of(p.baggage().getFirst().withPrice("30.00", 3)), List.of(), List.of()))), true);
        });

        FareRecheckResponse response = service.recheck(user(1), "TOK", requestWithBag("20.50"),
                FareRecheckService.Mode.BOOK);

        assertThat(response.currentPrice().amount()).isEqualByComparingTo("136.00");
        assertThat(response.fareStatus()).isZero();
        String json = jsonMapper.writeValueAsString(response.passengerFareCheckAncillaries());
        assertThat(json).startsWith("[{\"passengerRefId\":\"T1\",\"ancillaries\":[{\"route\":\"CAI/JED\","
                + "\"ancillaryCode\":\"B20\",\"ancillaryType\":\"Baggage\",\"amount\":\"30.00\","
                + "\"actualAmount\":3.0,\"expiresAt\":");
    }
}
