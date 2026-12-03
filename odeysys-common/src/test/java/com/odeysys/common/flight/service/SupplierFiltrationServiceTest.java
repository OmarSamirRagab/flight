package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.AirportCredentialRow;
import com.odeysys.common.flight.model.CredentialRouteRule;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SupplierFiltrationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SupplierFiltrationServiceTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 10);
    private SupplierFiltrationRepository repository;
    private ExchangeRateService rates;
    private SupplierFiltrationService service;

    @BeforeEach
    void setUp() {
        repository = mock(SupplierFiltrationRepository.class);
        rates = mock(ExchangeRateService.class);
        service = new SupplierFiltrationService(repository, rates);
        when(repository.airportCredentials(any())).thenReturn(List.of());
        when(repository.credentialRoutes(any())).thenReturn(List.of());
        when(repository.credentialsWithAirlines(any())).thenReturn(Set.of());
    }

    private static FlightSearchQuery query(TripType type, List<String> preferred, String... airports) {
        List<FlightSearchQuery.Leg> legs = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < airports.length; i += 2) {
            legs.add(new FlightSearchQuery.Leg(airports[i], airports[i + 1], DAY.plusDays(i), "1", List.of()));
        }
        return new FlightSearchQuery(type, legs, 1, 0, 0, false, preferred);
    }

    private static SupplierAccount account(String supplier, int credentialId, String currency, Integer classification) {
        return new SupplierAccount(1, supplier, 0, credentialId, "c", currency, 0, 1, 1, Map.of(), classification);
    }

    private static Map<String, Map<Integer, List<Integer>>> airportRules(AirportCredentialRow... rows) {
        return SupplierFiltrationService.groupAirportRules(Arrays.asList(rows));
    }

    @Test
    void airportWhitelistKeepsOnlyListedCredentials() {
        var rules = airportRules(new AirportCredentialRow("DXB", 5, 1), new AirportCredentialRow("DXB", 6, 1));
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("CAI", "DXB"), 5, rules)).isTrue();
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("CAI", "DXB"), 7, rules)).isFalse();
        // whitelisted airport without credential rows blocks everyone
        var empty = airportRules(new AirportCredentialRow("JED", null, 1));
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("JED"), 5, empty)).isFalse();
    }

    @Test
    void airportBlacklistRemovesListedCredentialsAndOtherCasesAllow() {
        var rules = airportRules(new AirportCredentialRow("DXB", 5, 2), new AirportCredentialRow("CAI", null, 0),
                new AirportCredentialRow("JED", null, null));
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("CAI", "DXB"), 5, rules)).isFalse();
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("CAI", "DXB"), 6, rules)).isTrue();
        assertThat(SupplierFiltrationService.airportsAllowed(Set.of("JED", "RUH"), 5, rules)).isTrue(); // null case
    }

    @Test
    void requestAirportsAndRoutesFollowLegacy() {
        FlightSearchQuery roundTrip = query(TripType.ROUND_TRIP, List.of(), "CAI", "DXB", "DXB", "CAI");
        assertThat(SupplierFiltrationService.requestAirports(roundTrip)).containsExactly("CAI", "DXB");
        assertThat(SupplierFiltrationService.requestRoutes(roundTrip)).containsExactly("CAI_DXB", "DXB_CAI");
        FlightSearchQuery multi = query(TripType.MULTI_CITY, List.of(), "CAI", "DXB", "DXB", "JED", "JED", "LONDON");
        assertThat(SupplierFiltrationService.requestAirports(multi)).containsExactly("CAI", "DXB", "JED", "LONDON");
        assertThat(SupplierFiltrationService.requestRoutes(multi)).containsExactly("CAI_DXB", "DXB_JED");
    }

    @Test
    void blacklistRouteRemovesCredentialOnlyWithoutAirlineRules() {
        List<CredentialRouteRule> rules = List.of(new CredentialRouteRule(5, true, "cai", "-11"));
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("CAI_DXB"), rules, false)).isFalse();
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("CAI_DXB"), rules, true)).isTrue();
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("JED_DXB"), rules, false)).isTrue();
    }

    @Test
    void whitelistRoutesMustCoverEveryRequestRoute() {
        List<CredentialRouteRule> rules = List.of(new CredentialRouteRule(5, false, "CAI", "ALL"),
                new CredentialRouteRule(5, false, "ALL", "ALL"), new CredentialRouteRule(5, false, "CAIRO", "DXB"));
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("CAI_DXB"), rules, false)).isTrue();
        // ALL->ALL and invalid codes are ignored, so DXB_CAI is not covered
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("CAI_DXB", "DXB_CAI"), rules, false)).isFalse();
        assertThat(SupplierFiltrationService.routesAllowed(Set.of("DXB_CAI"), List.of(), false)).isTrue();
    }

    @Test
    void pccClassificationCurrencyAndTripType() {
        assertThat(SupplierFiltrationService.searchClassification(1)).isTrue();
        assertThat(SupplierFiltrationService.searchClassification(2)).isTrue();
        assertThat(SupplierFiltrationService.searchClassification(0)).isFalse();
        assertThat(SupplierFiltrationService.searchClassification(null)).isFalse();

        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.of(new BigDecimal("50")));
        when(rates.rate("AED", "EGP", null)).thenReturn(Optional.of(BigDecimal.ZERO));
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.empty());
        assertThat(service.currencySupported("egp", "EGP")).isTrue();
        assertThat(service.currencySupported("USD", "EGP")).isTrue();
        assertThat(service.currencySupported("AED", "EGP")).isFalse();
        assertThat(service.currencySupported("SAR", "EGP")).isFalse();
        assertThat(service.currencySupported(null, "EGP")).isFalse();

        assertThat(SupplierFiltrationService.tripTypeSupported("FlyAdealKSA", TripType.MULTI_CITY)).isFalse();
        assertThat(SupplierFiltrationService.tripTypeSupported("FlyAdealKSA", TripType.ROUND_TRIP)).isTrue();
        assertThat(SupplierFiltrationService.tripTypeSupported("EgyptAirEgy", TripType.MULTI_CITY)).isTrue();
    }

    @Test
    void preferredAirlinesRemoveMostNdcSuppliersLikeLegacy() {
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of(), "EgyptAirEgy")).isTrue();
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("MS"), "EgyptAirEgy")).isFalse();
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("MS"), "NDCGal")).isTrue();
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("MS", "G9"), "AmadeusNDC")).isFalse();
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("FZ"), "FlyDubaiKSA")).isTrue();
        // "FlyDubi" (legacy misspelling in the supplier name) does not contain "FlyDubai"
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("FZ"), "FlyDubi")).isFalse();
        assertThat(SupplierFiltrationService.preferredAirlinesAllowed(List.of("G9"), "airarabiaksa")).isTrue();
    }

    @Test
    void filterAppliesEveryStepInOrderAndKeepsAccountOrder() {
        when(repository.airportCredentials(any())).thenReturn(List.of(new AirportCredentialRow("DXB", 2, 2)));
        when(repository.credentialRoutes(any())).thenReturn(List.of(new CredentialRouteRule(3, false, "JED", "ALL")));
        List<SupplierAccount> accounts = List.of(account("EgyptAirEgy", 1, "EGP", 1),
                account("EgyptAirUAE", 2, "EGP", 1), // blacklisted at DXB
                account("EgyptAirKSA", 3, "EGP", 2), // whitelist JED only
                account("EgyptAirUSA", 4, "EGP", 0), // not a search PCC
                account("EgyptAirKWI", 5, null, 1), // no currency
                account("FlyNas", 6, "egp", 2));

        List<SupplierAccount> kept = service.filter(accounts,
                query(TripType.ONE_WAY, List.of(), "CAI", "DXB"), "EGP");

        assertThat(kept).extracting(SupplierAccount::credentialId).containsExactly(1, 6);
    }

    @Test
    void routeRuleFailureMeansNoRouteFiltering() {
        when(repository.credentialRoutes(any())).thenThrow(new IllegalStateException("db down"));
        List<SupplierAccount> kept = service.filter(List.of(account("EgyptAirEgy", 1, "EGP", 1)),
                query(TripType.ONE_WAY, List.of(), "CAI", "DXB"), "EGP");
        assertThat(kept).hasSize(1);
    }
}
