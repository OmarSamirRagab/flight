package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.AirportCredentialRow;
import com.odeysys.common.flight.model.CredentialRouteRule;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SupplierFiltrationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Which of the agency's search accounts are searched: port of legacy
 * {@code FlightSearchFiltrationService.filterSupportedSupplier} for the suppliers the new search calls (NDC
 * integration service). Steps, in legacy order: airport white/blacklist per credential, credential route rules, PCC
 * classification, currency, multi-city support, preferred airlines. The search-PCC check is guaranteed by loading only
 * {@code PCC_CODE_TYPE = 0}; the cabin, exclude-LCC and search-hit checks have no effect on NDC suppliers.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierFiltrationService {

    /** Legacy {@code isSupplierAllowedForTripType}: suppliers that cannot search multi-city. */
    static final Set<String> NO_MULTI_CITY = Set.of("ShoraNDC", "IndiaAirLine", "AirSialNDC", "AirSialUSA",
            "AirSialUAE", "AirSialKSA", "AirSialKWI", "FlyAdealNDC", "FlyAdealUSA", "FlyAdealUAE", "FlyAdealKSA",
            "FlyAdealKWI", "SereneAir");
    /** GDS-type NDC suppliers (legacy {@code gdsContain} names served by the NDC integration service). */
    public static final Set<String> GDS_SUPPLIERS = Set.of("NDCGal", "AmdNDC", "AmadeusNDC", "AmadeusUAENDC",
            "AmadeusKSANDC", "NDCsbr", "TravelportNdc");
    /** Legacy {@code filterStaticPreferAirlineForGDS}: GDS suppliers do not search these preferred airlines. */
    static final Set<String> LCC_AIRLINES = Set.of("SG", "0S", "6E", "G9", "E5", "IX", "3O", "3L", "J9", "FT");
    private static final String ALL = "ALL";
    private static final String ALL_NUMERIC = "-11";

    private final SupplierFiltrationRepository repository;
    private final ExchangeRateService exchangeRates;

    /** The accounts to search, in their original order. */
    public List<SupplierAccount> filter(List<SupplierAccount> accounts, FlightSearchQuery query,
                                        String agencyCurrency) {
        if (accounts.isEmpty()) {
            return accounts;
        }
        List<SupplierAccount> result = logRemoved("airport white/blacklist", accounts, byAirports(accounts, query));
        result = logRemoved("credential routes", result, byRoutes(result, query));
        result = keep("PCC classification", result, account -> searchClassification(account.pccClassification()));
        result = keep("currency or exchange rate", result,
                account -> currencySupported(account.currency(), agencyCurrency));
        result = keep("trip type", result, account -> tripTypeSupported(account.supplierName(), query.tripType()));
        result = keep("preferred airlines", result,
                account -> preferredAirlinesAllowed(query.preferredAirlines(), account.supplierName()));
        if (result.size() != accounts.size()) {
            log.info("[SupplierFiltrationService][filter] {} of {} accounts kept", result.size(), accounts.size());
        }
        return result;
    }

    private static List<SupplierAccount> keep(String step, List<SupplierAccount> accounts,
                                              java.util.function.Predicate<SupplierAccount> allowed) {
        return logRemoved(step, accounts, accounts.stream().filter(allowed).toList());
    }

    /** Logs each account a step removed, so an empty search can be explained from the log. */
    private static List<SupplierAccount> logRemoved(String step, List<SupplierAccount> before,
                                                    List<SupplierAccount> after) {
        before.stream().filter(account -> !after.contains(account)).forEach(account -> log.info(
                "[SupplierFiltrationService][filter] {}/{} removed by {}", account.supplierName(),
                account.credentialId(), step));
        return after;
    }

    // ---- B. airport white/blacklist ----

    private List<SupplierAccount> byAirports(List<SupplierAccount> accounts, FlightSearchQuery query) {
        Set<String> airports = requestAirports(query);
        try {
            Map<String, Map<Integer, List<Integer>>> rules = groupAirportRules(repository.airportCredentials(airports));
            return keep(accounts, account -> airportsAllowed(airports, account.credentialId(), rules));
        } catch (RuntimeException e) {
            log.error("[SupplierFiltrationService][byAirports] airport filter skipped", e);
            return accounts;
        }
    }

    /** Legacy {@code FlightSearchRequestBean.getAirports}: multi-city every leg's airports, else the first leg's. */
    static Set<String> requestAirports(FlightSearchQuery query) {
        Set<String> airports = new LinkedHashSet<>();
        List<FlightSearchQuery.Leg> legs = query.tripType() == TripType.MULTI_CITY ? query.legs()
                : query.legs().isEmpty() ? List.of() : List.of(query.legs().getFirst());
        for (FlightSearchQuery.Leg leg : legs) {
            airports.add(leg.origin());
            airports.add(leg.destination());
        }
        airports.remove(null);
        return airports;
    }

    /** airport code → case type (null when both flags are set) → listed credential ids (null entries kept). */
    static Map<String, Map<Integer, List<Integer>>> groupAirportRules(List<AirportCredentialRow> rows) {
        Map<String, Map<Integer, List<Integer>>> grouped = new HashMap<>();
        for (AirportCredentialRow row : rows) {
            grouped.computeIfAbsent(row.airportCode(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(row.caseType(), k -> new ArrayList<>()).add(row.credentialId());
        }
        return grouped;
    }

    /** Legacy {@code AirportSupplierCredentialFilterServiceImpl.validateSupplierCredentialAirport}. */
    static boolean airportsAllowed(Set<String> airports, int credentialId,
                                   Map<String, Map<Integer, List<Integer>>> rules) {
        for (String airport : airports) {
            Map<Integer, List<Integer>> byCase = rules.get(airport);
            if (byCase == null || byCase.isEmpty()) {
                continue;
            }
            for (Map.Entry<Integer, List<Integer>> entry : byCase.entrySet()) {
                Integer caseType = entry.getKey();
                if (caseType == null) {
                    log.warn("[SupplierFiltrationService][airportsAllowed] airport {} has both a whitelist and a "
                            + "blacklist flag: treated as allowed", airport);
                    continue;
                }
                if (caseType == 1 && !entry.getValue().contains(credentialId)) {
                    return false;
                }
                if (caseType == 2 && entry.getValue().contains(credentialId)) {
                    return false;
                }
            }
        }
        return true;
    }

    // ---- C. credential route rules ----

    private List<SupplierAccount> byRoutes(List<SupplierAccount> accounts, FlightSearchQuery query) {
        Set<String> routes = requestRoutes(query);
        if (accounts.isEmpty() || routes.isEmpty()) {
            return accounts;
        }
        try {
            Set<Integer> ids = new LinkedHashSet<>();
            accounts.forEach(account -> ids.add(account.credentialId()));
            Map<Integer, List<CredentialRouteRule>> rules = new HashMap<>();
            repository.credentialRoutes(ids).forEach(rule ->
                    rules.computeIfAbsent(rule.credentialId(), k -> new ArrayList<>()).add(rule));
            Set<Integer> withAirlines = repository.credentialsWithAirlines(ids);
            return keep(accounts, account -> routesAllowed(routes,
                    rules.getOrDefault(account.credentialId(), List.of()),
                    withAirlines.contains(account.credentialId())));
        } catch (RuntimeException e) {
            log.error("[SupplierFiltrationService][byRoutes] route filter skipped", e);
            return accounts;
        }
    }

    /**
     * Legacy {@code SupplierCredentialRouteFilterServiceImpl.extractRequestRoutes}: "ORG_DST" of the first leg, every
     * multi-city leg, and the way back of a round trip; pairs whose codes are not 3 characters are skipped.
     */
    static Set<String> requestRoutes(FlightSearchQuery query) {
        Set<String> routes = new LinkedHashSet<>();
        if (query.legs().isEmpty()) {
            return routes;
        }
        FlightSearchQuery.Leg first = query.legs().getFirst();
        route(first.origin(), first.destination()).ifPresent(routes::add);
        if (query.tripType() == TripType.MULTI_CITY) {
            query.legs().forEach(leg -> route(leg.origin(), leg.destination()).ifPresent(routes::add));
        }
        if (query.tripType() == TripType.ROUND_TRIP) {
            route(first.destination(), first.origin()).ifPresent(routes::add);
        }
        return routes;
    }

    private static Optional<String> route(String origin, String destination) {
        if (origin == null || destination == null) {
            return Optional.empty();
        }
        String from = origin.trim().toUpperCase(Locale.ROOT);
        String to = destination.trim().toUpperCase(Locale.ROOT);
        return from.length() == 3 && to.length() == 3 ? Optional.of(from + "_" + to) : Optional.empty();
    }

    /**
     * Legacy {@code isCredentialAllowedOnRoutes}. A blacklisted route removes the credential only when it has no
     * airline rules: with airline rules legacy applied the blacklist later to the offers' airlines (not ported, the
     * credential is kept).
     */
    static boolean routesAllowed(Set<String> requestRoutes, List<CredentialRouteRule> rules, boolean hasAirlines) {
        if (rules.isEmpty()) {
            return true;
        }
        List<String[]> whitelist = new ArrayList<>();
        List<String[]> blacklist = new ArrayList<>();
        for (CredentialRouteRule rule : rules) {
            String origin = pattern(rule.origin());
            String destination = pattern(rule.destination());
            if (origin == null || destination == null || (ALL.equals(origin) && ALL.equals(destination))) {
                continue;
            }
            (rule.blacklist() ? blacklist : whitelist).add(new String[]{origin, destination});
        }
        if (!blacklist.isEmpty() && !hasAirlines
                && requestRoutes.stream().anyMatch(route -> blacklist.stream().anyMatch(p -> matches(p, route)))) {
            return false;
        }
        return whitelist.isEmpty()
                || requestRoutes.stream().allMatch(route -> whitelist.stream().anyMatch(p -> matches(p, route)));
    }

    private static String pattern(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (ALL_NUMERIC.equals(normalized) || ALL.equals(normalized)) {
            return ALL;
        }
        return normalized.length() == 3 ? normalized : null;
    }

    private static boolean matches(String[] pattern, String route) {
        String[] parts = route.split("_", 2);
        return parts.length == 2 && (ALL.equals(pattern[0]) || pattern[0].equals(parts[0]))
                && (ALL.equals(pattern[1]) || pattern[1].equals(parts[1]));
    }

    // ---- D. per-account checks ----

    /** D2, legacy {@code isSearchPccClassification}: 1 (flight search only) or 2 (both). */
    static boolean searchClassification(Integer pccClassification) {
        return pccClassification != null && (pccClassification == 1 || pccClassification == 2);
    }

    /** D3, legacy {@code isCurrencyFoundForSupplier}: same currency, or a non-zero global exchange rate. */
    boolean currencySupported(String credentialCurrency, String agencyCurrency) {
        if (credentialCurrency == null || agencyCurrency == null) {
            return false;
        }
        if (credentialCurrency.equalsIgnoreCase(agencyCurrency)) {
            return true;
        }
        try {
            return exchangeRates.rate(credentialCurrency, agencyCurrency, null)
                    .filter(rate -> rate.compareTo(BigDecimal.ZERO) != 0).isPresent();
        } catch (RuntimeException e) {
            log.error("[SupplierFiltrationService][currencySupported] {} -> {} rate unreadable", credentialCurrency,
                    agencyCurrency, e);
            return false;
        }
    }

    /** D4, legacy {@code isSupplierAllowedForTripType}. */
    static boolean tripTypeSupported(String supplierName, TripType tripType) {
        return tripType != TripType.MULTI_CITY || !NO_MULTI_CITY.contains(supplierName);
    }

    /**
     * D7, legacy {@code isPreferAllowedForVendor}: with preferred airlines, GDS suppliers are kept unless an LCC code is
     * preferred, and any other supplier only for its own airline among a few hard-coded LCCs. So most NDC suppliers
     * are not searched once a preferred airline is chosen (legacy behaviour, kept).
     */
    static boolean preferredAirlinesAllowed(Collection<String> preferred, String supplierName) {
        if (preferred == null || preferred.isEmpty()) {
            return true;
        }
        if (GDS_SUPPLIERS.contains(supplierName)) {
            return preferred.stream().noneMatch(LCC_AIRLINES::contains);
        }
        if (supplierName == null) {
            return false;
        }
        Set<String> codes = Set.copyOf(preferred);
        return (codes.contains("FZ") && (supplierName.contains("FlyDubai") || supplierName.contains("FlyDubaiUAE")))
                || (codes.contains("OV") && supplierName.contains("SalamAir"))
                || ((codes.contains("G9") || codes.contains("E5") || codes.contains("3L") || codes.contains("3O"))
                && (supplierName.contains("AirArbiaUAE") || supplierName.contains("AirArabiaEgypt")
                || supplierName.equalsIgnoreCase("AirArabiaKSA")))
                || (codes.contains("J9") && (supplierName.contains("JazeeraAirways")
                || supplierName.contains("JazeeraAirwaysKSA") || supplierName.contains("JazeeraAirwaysKWI")))
                || (codes.contains("FT") && (supplierName.contains("FlyEgypt") || supplierName.contains("FlyEgyptKSA")));
    }

    private static List<SupplierAccount> keep(List<SupplierAccount> accounts, Predicate<SupplierAccount> rule) {
        return accounts.stream().filter(rule).toList();
    }
}
