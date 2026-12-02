package com.odeysys.common.flight.search;

import com.odeysys.common.flight.connector.ShoppingConnector;
import com.odeysys.common.flight.connector.UpsellConnector;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.pricing.OfferPricer;
import com.odeysys.common.flight.supplier.SupplierAccount;
import com.odeysys.common.flight.supplier.SupplierAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlightUpsellServiceTest {

    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(10, 3, "AGN1", 5,
            "EGP", "c", "4", 1, 2);
    private static final FlightSearchQuery QUERY = new FlightSearchQuery(TripType.ONE_WAY, List.of(
            new FlightSearchQuery.Leg("CAI", "JED", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
    private static final SupplierAccount ACCOUNT = new SupplierAccount(7, "AJet", 0, 42, "cred", "USD", 0, 1, 1, Map.of());

    private OfferStore store;
    private UpsellConnector connector;
    private OfferPricer pricer;
    private FlightSearchService searchService;
    private FlightUpsellService service;

    static FlightOffer offer(String total) {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusHours(2), null, null, 120,
                "VF", "1", "VF", "1", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer.Journey journey = new FlightOffer.Journey("CAI", "JED", 0, "Economy", "VF", List.of(segment),
                new FlightOffer.JourneyFare(null, null, null, List.of()));
        return new FlightOffer("AJet", 0, 42, null, List.of(journey), List.of(),
                new FlightOffer.Price(BigDecimal.ONE, BigDecimal.ZERO, new BigDecimal(total), "EGP", BigDecimal.ONE,
                        "USD", BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "AJet", "EGY", "resp", "OFF", List.of("J")), null);
    }

    @BeforeEach
    void setUp() {
        store = mock(OfferStore.class);
        connector = mock(UpsellConnector.class);
        pricer = mock(OfferPricer.class);
        searchService = mock(FlightSearchService.class);
        SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
        when(accounts.findSearchAccounts(10, 3)).thenReturn(List.of(ACCOUNT));
        when(connector.supportsUpsell(ACCOUNT)).thenReturn(true);
        when(pricer.price(any(), any())).thenAnswer(inv -> inv.getArgument(0));
        when(searchService.applyResultFilters(any(), any())).thenAnswer(inv -> inv.getArgument(0));
        service = new FlightUpsellService(accounts, List.of(connector), store, pricer, searchService);
    }

    @Test
    void expiredOrForeignOfferIsNotAvailable() {
        when(store.find("x", "AGN1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.upsell(SEARCHER, "x", false))
                .isInstanceOf(FlightUpsellService.OfferNotAvailableException.class);
    }

    @Test
    void unsupportedSupplierSaysSo() {
        when(store.find("x", "AGN1")).thenReturn(Optional.of(new OfferStore.StoredOffer("x", "AGN1", 5, QUERY, offer("100"))));
        when(connector.supportsUpsell(ACCOUNT)).thenReturn(false);
        assertThat(service.upsell(SEARCHER, "x", false).supported()).isFalse();
    }

    @Test
    void upsellOffersArePricedSortedAndStored() {
        when(store.find("x", "AGN1")).thenReturn(Optional.of(new OfferStore.StoredOffer("x", "AGN1", 5, QUERY, offer("100"))));
        FlightOffer dear = offer("300");
        FlightOffer cheap = offer("200");
        FlightOffer free = offer("0");
        when(connector.upsell(any(), any(), any(), any())).thenReturn(new ShoppingConnector.Result(List.of(dear, cheap, free), null));

        FlightUpsellService.Outcome outcome = service.upsell(SEARCHER, "x", true);

        assertThat(outcome.supported()).isTrue();
        assertThat(outcome.tripType()).isEqualTo(TripType.ONE_WAY);
        assertThat(outcome.offers().values()).containsExactly(cheap, dear);
        verify(store).saveAll(anyMap());
    }

    @Test
    void supplierErrorIsNotAvailable() {
        when(store.find("x", "AGN1")).thenReturn(Optional.of(new OfferStore.StoredOffer("x", "AGN1", 5, QUERY, offer("100"))));
        when(connector.upsell(any(), any(), any(), any())).thenReturn(ShoppingConnector.Result.failed("NDC 409"));
        assertThatThrownBy(() -> service.upsell(SEARCHER, "x", false))
                .isInstanceOf(FlightUpsellService.OfferNotAvailableException.class);
    }
}
