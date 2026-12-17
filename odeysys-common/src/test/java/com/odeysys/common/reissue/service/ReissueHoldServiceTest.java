package com.odeysys.common.reissue.service;

import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.GoneException;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.QuoteSigner;
import com.odeysys.common.reissue.ReissueErrorCode;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueServer;
import com.odeysys.common.reissue.ReissueServer.Reply;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.dto.ReissueFareResponse;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.dto.ReissueSearchRequest.Route;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static com.odeysys.common.reissue.service.ReissueEligibilityServiceTest.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Selecting and re-checking an offer: what is held, the lock, and the reprice. */
class ReissueHoldServiceTest {

    private final ReissueGuards guards = mock(ReissueGuards.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final ReissueRepository repository = mock(ReissueRepository.class);
    private final PricingDataRepository pricingData = mock(PricingDataRepository.class);
    private final PricingRuleRepository rules = mock(PricingRuleRepository.class);
    private final ReissueHoldStore store = mock(ReissueHoldStore.class);
    private final ReissueLockStore locks = mock(ReissueLockStore.class);
    private final QuoteSigner signer = new QuoteSigner("test-secret", Duration.ofMinutes(20));
    private final ReissueSession session = new ReissueSession(signer);
    private final ReissueSearchMetadata metadata = new ReissueSearchMetadata(signer, JSON);
    private final CoreServiceReissueClient client = new CoreServiceReissueClient(JSON);
    private final ReissueOfferMapper mapper = new ReissueOfferMapper(rates, repository, pricingData);
    private final ReissuePricer pricer = new ReissuePricer(rules);
    private final ReissueSearchService search = new ReissueSearchService(guards, metadata, client, mapper, pricer,
            session, store);
    private final ReissueHoldService service = new ReissueHoldService(guards, session, store, locks, client, mapper,
            pricer, search);
    private ReissueServer server;
    private ReissueBooking booking;

    @BeforeEach
    void start() throws IOException {
        server = new ReissueServer();
        booking = ReissueFixtures.booking("TravelportNdc");
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, true));
        when(guards.account(booking)).thenReturn(Optional.of(ReissueFixtures.account("TravelportNdc", server.url())));
        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.of(new BigDecimal("50")));
        when(repository.airports(any())).thenReturn(Map.of(
                "CAI", new ReissueRepository.AirportRow("CAI", "Cairo Intl", "Cairo", "Egypt", 1, 64),
                "DXB", new ReissueRepository.AirportRow("DXB", "Dubai Intl", "Dubai", "UAE", 2, 9)));
        when(pricingData.airlines(any())).thenReturn(Map.of("MS", new PricingDataRepository.Airline("EgyptAir", 1)));
        when(rules.activeRules()).thenReturn(List.of(ReissueSearchServiceTest.rule(4, "TravelportNdc", 100)));
        when(locks.acquire(eq(REF), any())).thenReturn(true);
        when(store.hold(any())).thenReturn("TKN");
    }

    @AfterEach
    void stop() {
        server.close();
    }

    /** Runs a search with the given offers and answers the browser's copy of one of them, as the frontend sends it. */
    private Graph searched(String offers, String offerId) {
        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(200,
                ReissueSearchServiceTest.RESHOP.replaceFirst("(?s)\"offers\":\\[.*]}$", "\"offers\":[" + offers + "]}")));
        ReissueGraph.SearchResponse response = search.search(REF, new ReissueSearchRequest(List.of(
                new Route(1, "10-03-2027", null, null, "CAI", "DXB"), new Route(2, "15-03-2027", null, null, "DXB",
                        "CAI")), List.of(1, 2), metadata.issue(REF, true, true, "R-1")), ReissueFixtures.actor());
        ArgumentCaptor<Graph> saved = ArgumentCaptor.forClass(Graph.class);
        verify(store).saveSearch(eq(REF), eq("55"), saved.capture(), anyLong());
        when(store.search(REF, "55")).thenReturn(Optional.of(saved.getValue()));
        Map<String, Offer> one = new LinkedHashMap<>();
        one.put(offerId, response.offers().get(offerId));
        return new Graph(response.segments(), response.journeys(), response.priceClasses(), response.baggageDetails(),
                one, "OneWay");
    }

    private static Graph withTotal(Graph graph, String offerId, String total) {
        Offer offer = graph.offers().get(offerId);
        ReissueGraph.Pricing p = offer.reissuePricing();
        return graph.withOffers(Map.of(offerId, offer.withPricing(p.with(p.additionalTotalBaseAmount(), p.changeFee(),
                null, new Money(new BigDecimal(total), "EGP"), p.passengerFareBreakdowns()))));
    }

    @Test
    void theOfferIsHeldAsTheServerPricedItNotAsTheBrowserSentIt() {
        Graph browser = withTotal(searched(ReissueSearchServiceTest.OFFER.formatted("O1", 50, 50), "O1"), "O1", "1");

        ReissueFareResponse.Hold response = service.cacheOffer(REF, browser, ReissueFixtures.actor());

        assertThat(response.currentPrice()).isEqualTo(new Money(new BigDecimal("3100.0"), "EGP"));
        assertThat(response.oldPrice()).isEqualTo(response.currentPrice());
        assertThat(response.fareStatus()).isEqualTo(ReissueFareResponse.EQUAL);
        assertThat(response.flight()).isNull();
        assertThat(response.flightToken()).isEqualTo("TKN");
        ArgumentCaptor<HeldOffer> held = ArgumentCaptor.forClass(HeldOffer.class);
        verify(store).hold(held.capture());
        assertThat(held.getValue().selectedOffer().tripType()).isEqualTo("RoundTrip");
        assertThat(held.getValue().selectedOffer().offers().get("O1").reissuePricing().markup().amount())
                .isEqualByComparingTo("1500");
        assertThat(held.getValue().selectedOffer().priceClasses()).containsOnlyKeys("P1");
        assertThat(held.getValue().responseId()).isEqualTo("R-2");
        assertThat(held.getValue().repriceRequired()).isTrue();
        assertThat(JSON.writeValueAsString(response)).startsWith("{\"oldPrice\":{\"amount\":3100.0,\"currency\":"
                + "\"EGP\"},\"currentPrice\":{\"amount\":3100.0,\"currency\":\"EGP\"},\"fareStatus\":2,"
                + "\"flightToken\":\"TKN\"}");
    }

    @Test
    void aSelectionThatCannotBeVerifiedIsRefusedBeforeTheLock() {
        Graph browser = searched(ReissueSearchServiceTest.OFFER.formatted("O1", 50, 50), "O1");
        assertThatThrownBy(() -> service.cacheOffer(REF, browser.withOffers(Map.of()), ReissueFixtures.actor()))
                .isInstanceOf(BadRequestException.class).hasMessage(ReissueMessages.CACHE_OFFER_CARDINALITY)
                .satisfies(e -> assertThat(((AppException) e).getCode())
                        .isEqualTo(ReissueErrorCode.REISSUE_CACHE_OFFER_CARDINALITY));
        Offer offer = browser.offers().get("O1");
        assertThatThrownBy(() -> service.cacheOffer(REF, browser.withOffers(Map.of("O9", offer)),
                ReissueFixtures.actor())).hasMessage(ReissueMessages.INVALID_SEARCH_METADATA);
        assertThatThrownBy(() -> service.cacheOffer(REF, browser.withOffers(Map.of("O1", offer.withMetadata(
                offer.metadata().withState("R-X", "O1")))), ReissueFixtures.actor()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.cacheOffer(REF, browser.withOffers(Map.of("O1", offer.withMetadata(
                offer.metadata().signed(offer.metadata().fare(), offer.metadata().expiresAt(), null)))),
                ReissueFixtures.actor())).isInstanceOf(GoneException.class);
        when(store.search(REF, "55")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.cacheOffer(REF, browser, ReissueFixtures.actor()))
                .isInstanceOf(GoneException.class).hasMessage(ReissueMessages.SEARCH_RESULTS_EXPIRED);
        verify(locks, never()).acquire(any(), any());
    }

    @Test
    void anotherUsersLockRefusesAndNothingIsHeld() {
        Graph browser = searched(ReissueSearchServiceTest.OFFER.formatted("O1", 50, 50), "O1");
        when(locks.acquire(eq(REF), any())).thenReturn(false);
        assertThatThrownBy(() -> service.cacheOffer(REF, browser, ReissueFixtures.actor()))
                .isInstanceOf(ConflictException.class).hasMessage(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);
        verify(store, never()).hold(any());
    }

    @Test
    void anOfferPricedOnlyOnRequestIsRepricedAndAFailureReleasesTheLock() {
        String unpriced = ReissueSearchServiceTest.OFFER.formatted("O1", 50, 50)
                .replace("\"isRepriceRequired\":true", "\"isRepriceRequired\":true,\"isFareConfirmRequired\":true");
        Graph browser = searched(unpriced, "O1");
        server.replies.put(CoreServiceReissueClient.REPRICE_PATH, new Reply(200, """
                {"responseId":"R-3","journeys":%s,"flightSegments":%s,"selectedOffer":%s}""".formatted(
                "{\"J1\":{\"origin\":\"CAI\",\"destination\":\"DXB\",\"segmentRefIds\":[\"S1\"]},"
                        + "\"J2\":{\"origin\":\"DXB\",\"destination\":\"CAI\",\"segmentRefIds\":[\"S2\"]}}",
                "{\"S1\":{\"origin\":\"CAI\",\"destination\":\"DXB\",\"departureDateTime\":\"2027-03-10T10:00:00\","
                        + "\"marketingCarrierCode\":\"MS\"},\"S2\":{\"origin\":\"DXB\",\"destination\":\"CAI\","
                        + "\"departureDateTime\":\"2027-03-15T10:00:00\",\"marketingCarrierCode\":\"MS\"}}",
                ReissueSearchServiceTest.OFFER.formatted("O1-R", 60, 60))));

        ReissueFareResponse.Hold response = service.cacheOffer(REF, browser, ReissueFixtures.actor());

        assertThat(server.requests.getLast()).isEqualTo(CoreServiceReissueClient.REPRICE_PATH
                + " {\"supplier\":\"TRAVELPORT_NDC\",\"credential\":\"EG\",\"offerId\":\"O1\",\"responseId\":\"R-2\"}");
        // The penalty went from 50 to 60 USD: 500 EGP more.
        assertThat(response.currentPrice().amount()).isEqualByComparingTo("3600");
        assertThat(response.oldPrice().amount()).isEqualByComparingTo("3100");
        assertThat(response.fareStatus()).isEqualTo(ReissueFareResponse.UP);
        assertThat(response.flight().offers()).containsOnlyKeys("O1-R");
        assertThat(response.flight().offers().get("O1-R").reissuePricing().markup()).isNull();

        server.replies.put(CoreServiceReissueClient.REPRICE_PATH, new Reply(422,
                "{\"errorCode\":\"NO_EXCHANGE_OPTIONS_AVAILABLE\"}"));
        assertThatThrownBy(() -> service.cacheOffer(REF, browser, ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
        verify(locks).release(eq(REF), any());
    }

    @Test
    void onlyTheCurrentHoldOfTheCallerIsRechecked() {
        Graph held = searched(ReissueSearchServiceTest.OFFER.formatted("O1", 50, 50), "O1");
        HeldOffer hold = new HeldOffer(REF, "55", "H1", withTotal(held, "O1", "3100.0"), "R-2", "O1", false,
                ReissueSession.now() + 600);
        assertThatThrownBy(() -> service.fareConfirmation(REF, "NOPE", ReissueFixtures.actor()))
                .isInstanceOf(GoneException.class).hasMessage(ReissueMessages.HELD_OFFER_EXPIRED);
        when(store.read("TKN")).thenReturn(Optional.of(new HeldOffer(REF, "77", "H1", hold.selectedOffer(), "R-2",
                "O1", false, hold.expiresAt())));
        assertThatThrownBy(() -> service.fareConfirmation(REF, "TKN", ReissueFixtures.actor()))
                .isInstanceOf(ConflictException.class).hasMessage(ReissueMessages.HELD_OFFER_INVALID);
        when(store.read("TKN")).thenReturn(Optional.of(hold));
        when(locks.current(REF)).thenReturn(new ReissueLockStore.Owner("55", "H0", false));
        assertThatThrownBy(() -> service.fareConfirmation(REF, "TKN", ReissueFixtures.actor()))
                .isInstanceOf(GoneException.class);

        when(locks.current(REF)).thenReturn(new ReissueLockStore.Owner("55", "H1", false));
        ReissueFareResponse.Check check = service.fareConfirmation(REF, "TKN", ReissueFixtures.actor());
        assertThat(check.fareStatus()).isEqualTo(ReissueFareResponse.EQUAL);
        assertThat(JSON.writeValueAsString(check)).isEqualTo("{\"oldPrice\":{\"amount\":3100.0,\"currency\":\"EGP\"},"
                + "\"currentPrice\":{\"amount\":3100.0,\"currency\":\"EGP\"},\"fareStatus\":2}");

        when(store.read("TKN")).thenReturn(Optional.of(new HeldOffer(REF, "55", "H1", hold.selectedOffer(), "R-2",
                "O1", false, ReissueSession.now() - 1)));
        assertThatThrownBy(() -> service.fareConfirmation(REF, "TKN", ReissueFixtures.actor()))
                .isInstanceOf(GoneException.class).hasMessage(ReissueMessages.SEARCH_RESULTS_EXPIRED);
        verify(locks).release(eq(REF), eq(new ReissueLockStore.Owner("55", "H1", false)));
        verify(store).delete("TKN");

        when(locks.current(REF)).thenReturn(new ReissueLockStore.Owner("55", "H1", true));
        assertThatThrownBy(() -> service.fareConfirmation(REF, "TKN", ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.REISSUE_IN_PROGRESS);
    }
}
