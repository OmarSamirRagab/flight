package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.model.AirportRef;
import com.odeysys.common.flight.model.AirportRoute;
import com.odeysys.common.flight.model.CredentialCode;
import com.odeysys.common.flight.model.DealCodeRule;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.DealCodeRepository;
import com.odeysys.common.flight.repository.PromoCodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchCodesServiceTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 10);
    private static final List<AirportRoute> CAI_DXB = List.of(new AirportRoute("CAI", "DXB"));
    /** CAI airport 1 in country 60, DXB airport 2 in country 70. */
    private static final Map<String, AirportRef> AIRPORTS = Map.of("CAI", new AirportRef("CAI", 1, 60),
            "DXB", new AirportRef("DXB", 2, 70));

    private DealCodeRepository deals;
    private PromoCodeRepository promos;
    private SearchCodesService service;

    @BeforeEach
    void setUp() {
        deals = mock(DealCodeRepository.class);
        promos = mock(PromoCodeRepository.class);
        service = new SearchCodesService(deals, promos, new NdcSupplierCatalog());
        when(deals.airports(any())).thenReturn(AIRPORTS);
    }

    private static DealCodeRule.Place place(int id, boolean source, boolean blacklist) {
        return new DealCodeRule.Place(id, source, blacklist);
    }

    private static DealCodeRule byCountry(int credentialId, String code, DealCodeRule.Place... countries) {
        return new DealCodeRule(1, credentialId, code, 1, List.of(countries), List.of());
    }

    private static DealCodeRule byAirport(DealCodeRule.Place... airports) {
        return new DealCodeRule(1, 9, "D", 0, List.of(), List.of(airports));
    }

    private static SupplierAccount account(int supplierId, String supplier, int credentialId) {
        return new SupplierAccount(supplierId, supplier, 0, credentialId, "c", "USD", 0, 1, 1, Map.of(), 1);
    }

    private static FlightSearchQuery oneWay() {
        return new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "DXB", DAY, "1",
                List.of())), 1, 0, 0);
    }

    @Test
    void dealByCountryNeedsOriginAndDestinationCountry() {
        assertThat(SearchCodesService.dealValid(byCountry(9, "D", place(60, true, false), place(-11, false, false)),
                CAI_DXB, AIRPORTS)).isTrue();
        assertThat(SearchCodesService.dealValid(byCountry(9, "D", place(60, true, false), place(60, false, false)),
                CAI_DXB, AIRPORTS)).isFalse();
        assertThat(SearchCodesService.dealValid(new DealCodeRule(1, 9, "D", null, List.of(), List.of()), CAI_DXB,
                AIRPORTS)).isFalse();
    }

    @Test
    void dealByAirportBlacklistWinsOverWhitelist() {
        assertThat(SearchCodesService.dealValid(byAirport(place(-11, true, false), place(2, false, false)),
                CAI_DXB, AIRPORTS)).isTrue();
        assertThat(SearchCodesService.dealValid(byAirport(place(-11, true, false), place(-11, false, false),
                place(2, false, true)), CAI_DXB, AIRPORTS)).isFalse();
        assertThat(SearchCodesService.dealValid(byAirport(place(1, true, false)), CAI_DXB, AIRPORTS)).isFalse();
        // the first route decides: blacklisted on the way back is not reached once the way out is valid
        List<AirportRoute> roundTrip = List.of(new AirportRoute("CAI", "DXB"), new AirportRoute("DXB", "CAI"));
        assertThat(SearchCodesService.dealValid(byAirport(place(1, true, false), place(2, false, false),
                place(2, true, true)), roundTrip, AIRPORTS)).isTrue();
    }

    @Test
    void dealCodesGoOnlyToNdcGalAndEthiopianByCredentialInQueryOrder() {
        when(deals.findActive(any(), eq(DAY), any())).thenReturn(List.of(
                byCountry(11, "NEW", place(-11, true, false), place(-11, false, false)),
                byCountry(11, "OLD", place(-11, true, false), place(-11, false, false)),
                byCountry(11, "NEW", place(-11, true, false), place(-11, false, false)),
                byCountry(12, "ETH", place(-11, true, false), place(-11, false, false)),
                byCountry(13, "AMD", place(-11, true, false), place(-11, false, false))));
        List<SupplierAccount> accounts = List.of(account(100, "NDCGal", 11), account(200, "EthiopianEGY", 12),
                account(300, "AmadeusNDC", 13), account(400, "EgyptAirEgy", 14));

        Map<Integer, SearchCodes> codes = service.codes(accounts, oneWay());

        assertThat(codes.get(11).dealCodes()).containsExactly("NEW", "OLD", "NEW");
        assertThat(codes.get(12).dealCodes()).containsExactly("ETH");
        assertThat(codes).doesNotContainKeys(13, 14);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<Integer, ? extends java.util.Collection<Integer>>> filter =
                ArgumentCaptor.forClass(Map.class);
        verify(deals).findActive(filter.capture(), eq(DAY), any());
        assertThat(filter.getValue()).containsOnlyKeys(100, 300);
    }

    @Test
    void withoutGdsAccountsTheDealQueryHasNoSupplierFilter() {
        when(deals.findActive(any(), any(), any())).thenReturn(List.of());
        service.codes(List.of(account(200, "EthiopianUAE", 12)), oneWay());
        verify(deals).findActive(eq(Map.of()), eq(DAY), any());
    }

    @Test
    void promoCodesAreDistinctPerCredentialForNdcAccounts() {
        when(deals.findActive(any(), any(), any())).thenReturn(List.of());
        when(promos.findApplicable(eq(Set.of(14)), eq(CAI_DXB), any(), eq(DAY))).thenReturn(List.of(
                new CredentialCode(14, "P1"), new CredentialCode(14, "P2"), new CredentialCode(14, "P1")));

        Map<Integer, SearchCodes> codes = service.codes(List.of(account(400, "EgyptAirEgy", 14),
                account(500, "Amadeus", 15)), oneWay());

        assertThat(codes.get(14).promoCodes()).containsExactly("P1", "P2");
        assertThat(codes.get(14).dealCodes()).isEmpty();
    }

    @Test
    void codeRoutesFollowTripType() {
        FlightSearchQuery roundTrip = new FlightSearchQuery(TripType.ROUND_TRIP, List.of(
                new FlightSearchQuery.Leg("CAI", "DXB", DAY, "1", List.of()),
                new FlightSearchQuery.Leg("DXB", "CAI", DAY.plusDays(5), "1", List.of())), 1, 0, 0);
        assertThat(AirportRoute.of(roundTrip)).containsExactly(new AirportRoute("CAI", "DXB"),
                new AirportRoute("DXB", "CAI"));
        FlightSearchQuery multi = new FlightSearchQuery(TripType.MULTI_CITY, List.of(
                new FlightSearchQuery.Leg("CAI", "DXB", DAY, "1", List.of()),
                new FlightSearchQuery.Leg("DXB", "JED", DAY.plusDays(5), "1", List.of())), 1, 0, 0);
        assertThat(AirportRoute.of(multi)).containsExactly(new AirportRoute("CAI", "DXB"),
                new AirportRoute("DXB", "JED"));
    }
}
