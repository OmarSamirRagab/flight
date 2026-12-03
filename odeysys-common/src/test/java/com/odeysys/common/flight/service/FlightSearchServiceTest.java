package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.BlackoutFlightRepository;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Wiring of supplier filtration, search codes and sponsored flights into the search. */
class FlightSearchServiceTest {

    private static final FlightSearchQuery QUERY = new FlightSearchQuery(TripType.ONE_WAY, List.of(
            new FlightSearchQuery.Leg("CAI", "DXB", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
    private static final FlightSearchService.Searcher SEARCHER = new FlightSearchService.Searcher(10, 3, "AGN", 5,
            "EGP", "corr", "60", 1, 2);

    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final ShoppingConnector connector = mock(ShoppingConnector.class);
    private final OfferPricer pricer = mock(OfferPricer.class);
    private final BlackoutFlightRepository blackout = mock(BlackoutFlightRepository.class);
    private final SupplierFiltrationService filtration = mock(SupplierFiltrationService.class);
    private final SearchCodesService codes = mock(SearchCodesService.class);
    private final SponsoredFlightService sponsored = mock(SponsoredFlightService.class);
    private final FlightSearchService service = new FlightSearchService(accounts, List.of(connector),
            mock(OfferStore.class), pricer, mock(SystemSettingService.class), blackout,
            mock(PricingDataRepository.class), filtration, codes, sponsored, Duration.ofSeconds(5), 5);

    private static SupplierAccount account(int credentialId) {
        return new SupplierAccount(1, "EgyptAirEgy", 0, credentialId, "c", "EGP", 0, 1, 1, Map.of(), 1);
    }

    private static FlightOffer offer() {
        return new FlightOffer("EgyptAirEgy", 0, 2, null, List.of(), List.of(), new FlightOffer.Price(BigDecimal.ONE,
                BigDecimal.ZERO, BigDecimal.ONE, "EGP", BigDecimal.ONE, "EGP", BigDecimal.ONE), null, null, false,
                false, null, null);
    }

    @Test
    void searchesOnlyFilteredAccountsWithTheirCodesAndMarksTheSponsoredOffer() {
        List<SupplierAccount> all = List.of(account(1), account(2));
        when(accounts.findSearchAccounts(10, 3)).thenReturn(all);
        when(filtration.filter(all, QUERY, "EGP")).thenReturn(List.of(account(2)));
        SearchCodes searchCodes = new SearchCodes(List.of("D"), List.of("P"));
        when(codes.codes(List.of(account(2)), QUERY)).thenReturn(Map.of(2, searchCodes));
        when(connector.supports(any())).thenReturn(true);
        when(connector.search(any(), any(), any())).thenReturn(new ShoppingConnector.Result(List.of(offer()), null));
        when(pricer.price(anyList(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(blackout.activeRules()).thenReturn(List.of());
        when(sponsored.sponsoredOfferId(eq("60"), eq(TripType.ONE_WAY), any())).thenAnswer(invocation ->
                ((Map<String, FlightOffer>) invocation.getArgument(2)).keySet().iterator().next());

        FlightSearchService.Outcome outcome = service.search(SEARCHER, QUERY);

        ArgumentCaptor<SupplierAccount> searched = ArgumentCaptor.forClass(SupplierAccount.class);
        ArgumentCaptor<ShoppingConnector.Context> context = ArgumentCaptor.forClass(ShoppingConnector.Context.class);
        verify(connector).search(searched.capture(), eq(QUERY), context.capture());
        assertThat(searched.getValue().credentialId()).isEqualTo(2);
        assertThat(context.getValue().codes()).isEqualTo(searchCodes);
        assertThat(outcome.offers()).hasSize(1);
        assertThat(outcome.sponsoredOfferId()).isEqualTo(outcome.offers().keySet().iterator().next());
    }

    @Test
    void everyAccountFilteredOutIsNoAccounts() {
        when(accounts.findSearchAccounts(10, 3)).thenReturn(List.of(account(1)));
        when(filtration.filter(any(), any(), any())).thenReturn(List.of());

        assertThat(service.search(SEARCHER, QUERY).hasAccounts()).isFalse();
        verify(connector, never()).search(any(), any(), any());
    }
}
