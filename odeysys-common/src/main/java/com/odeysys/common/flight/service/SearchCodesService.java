package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.model.AirportRef;
import com.odeysys.common.flight.model.AirportRoute;
import com.odeysys.common.flight.model.CredentialCode;
import com.odeysys.common.flight.model.DealCodeRule;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.DealCodeRepository;
import com.odeysys.common.flight.repository.PromoCodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deal codes (legacy {@code GDSDealCodeService} as used by the search) and admin promo codes (legacy
 * {@code PromoCodeSearchService.attachPromoCodesToSuppliers}) of each searched account, sent in the NDC search request.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchCodesService {

    /** Legacy NDC suppliers that send deal codes: NDCGal and the Ethiopian family. */
    static final String DEAL_CODE_GDS_SUPPLIER = "NDCGal";
    static final String DEAL_CODE_SERVICE_SUPPLIER = "Ethiopian";
    private static final int ALL = -11;

    private final DealCodeRepository dealCodes;
    private final PromoCodeRepository promoCodes;
    private final NdcSupplierCatalog catalog;

    /** Codes by credential id; accounts without codes are absent. Failures are logged and give no codes. */
    public Map<Integer, SearchCodes> codes(List<SupplierAccount> accounts, FlightSearchQuery query) {
        if (accounts.isEmpty() || query.legs().isEmpty()) {
            return Map.of();
        }
        List<AirportRoute> routes = AirportRoute.of(query);
        LocalDate travelDate = query.legs().getFirst().date();
        LocalDateTime now = LocalDateTime.now();
        Map<Integer, List<String>> deals = Map.of();
        Map<Integer, List<String>> promos = Map.of();
        try {
            deals = dealCodes(accounts, routes, travelDate, now);
        } catch (RuntimeException e) {
            log.warn("[SearchCodesService][codes] deal codes skipped: {}", rootMessage(e));
        }
        try {
            promos = promoCodes(accounts, routes, travelDate, now);
        } catch (RuntimeException e) {
            log.warn("[SearchCodesService][codes] promo codes skipped: {}", rootMessage(e));
        }
        Map<Integer, SearchCodes> codes = new HashMap<>();
        for (SupplierAccount account : accounts) {
            List<String> deal = deals.getOrDefault(account.credentialId(), List.of());
            List<String> promo = promos.getOrDefault(account.credentialId(), List.of());
            if (!deal.isEmpty() || !promo.isEmpty()) {
                codes.put(account.credentialId(), new SearchCodes(deal, promo));
            }
        }
        return codes;
    }

    /** NDCGal and the suppliers the NDC service serves as "Ethiopian". */
    boolean sendsDealCodes(SupplierAccount account) {
        return DEAL_CODE_GDS_SUPPLIER.equals(account.supplierName()) || catalog.find(account.supplierName())
                .filter(s -> DEAL_CODE_SERVICE_SUPPLIER.equals(s.serviceSupplier())).isPresent();
    }

    private Map<Integer, List<String>> dealCodes(List<SupplierAccount> accounts, List<AirportRoute> routes,
                                                 LocalDate travelDate, LocalDateTime now) {
        List<SupplierAccount> eligible = accounts.stream().filter(this::sendsDealCodes).toList();
        if (eligible.isEmpty()) {
            return Map.of();
        }
        // Legacy query filter: the GDS search accounts; none -> no supplier filter (lets Ethiopian get codes).
        Map<Integer, Set<Integer>> gdsCredentials = new LinkedHashMap<>();
        accounts.stream().filter(a -> SupplierFiltrationService.GDS_SUPPLIERS.contains(a.supplierName()))
                .forEach(a -> gdsCredentials.computeIfAbsent(a.supplierId(), k -> new LinkedHashSet<>())
                        .add(a.credentialId()));
        List<DealCodeRule> rules = dealCodes.findActive(gdsCredentials, travelDate, now);
        if (rules.isEmpty()) {
            return Map.of();
        }
        Set<String> airportCodes = new LinkedHashSet<>();
        routes.forEach(r -> {
            airportCodes.add(r.origin());
            airportCodes.add(r.destination());
        });
        Map<String, AirportRef> airports = dealCodes.airports(airportCodes);
        Set<Integer> eligibleCredentials = new LinkedHashSet<>();
        eligible.forEach(a -> eligibleCredentials.add(a.credentialId()));
        Map<Integer, List<String>> byCredential = new HashMap<>();
        for (DealCodeRule rule : rules) {
            if (rule.dealCode() != null && eligibleCredentials.contains(rule.credentialId())
                    && dealValid(rule, routes, airports)) {
                byCredential.computeIfAbsent(rule.credentialId(), k -> new ArrayList<>()).add(rule.dealCode());
            }
        }
        return byCredential;
    }

    /**
     * Legacy deal code route check. By country ({@code IS_COUNTRY_SELECTED = 1}): some route has an origin country row
     * (-11 or the origin's country) and a destination country row. By airport (0): routes in order; a blacklisted
     * origin or destination airport invalidates the deal, a whitelisted origin and destination (-11 or the airport)
     * validates it. Any other value: not valid.
     */
    static boolean dealValid(DealCodeRule rule, List<AirportRoute> routes, Map<String, AirportRef> airports) {
        Integer selected = rule.countrySelected();
        if (selected == null) {
            return false;
        }
        if (selected == 1) {
            for (AirportRoute route : routes) {
                Integer from = countryOf(airports.get(route.origin()));
                Integer to = countryOf(airports.get(route.destination()));
                boolean origin = rule.countries().stream().anyMatch(p -> p.source() && matches(p.id(), from));
                boolean destination = rule.countries().stream().anyMatch(p -> !p.source() && matches(p.id(), to));
                if (origin && destination) {
                    return true;
                }
            }
            return false;
        }
        if (selected == 0) {
            for (AirportRoute route : routes) {
                Integer from = idOf(airports.get(route.origin()));
                Integer to = idOf(airports.get(route.destination()));
                boolean blacklisted = rule.airports().stream().anyMatch(p -> p.blacklist() && (p.source()
                        ? from != null && p.id() == from : to != null && p.id() == to));
                if (blacklisted) {
                    return false;
                }
                boolean origin = rule.airports().stream().anyMatch(p -> !p.blacklist() && p.source()
                        && matches(p.id(), from));
                boolean destination = rule.airports().stream().anyMatch(p -> !p.blacklist() && !p.source()
                        && matches(p.id(), to));
                if (origin && destination) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matches(int placeId, Integer value) {
        return placeId == ALL || (value != null && placeId == value);
    }

    private static Integer countryOf(AirportRef airport) {
        return airport == null ? null : airport.countryId();
    }

    private static Integer idOf(AirportRef airport) {
        return airport == null ? null : airport.airportId();
    }

    /** Admin promo codes of every NDC account, distinct per credential. */
    private Map<Integer, List<String>> promoCodes(List<SupplierAccount> accounts, List<AirportRoute> routes,
                                                  LocalDate travelDate, LocalDateTime now) {
        Set<Integer> ids = new LinkedHashSet<>();
        accounts.stream().filter(a -> catalog.find(a.supplierName()).isPresent())
                .forEach(a -> ids.add(a.credentialId()));
        if (ids.isEmpty()) {
            return Map.of();
        }
        return groupDistinct(promoCodes.findApplicable(ids, routes, now, travelDate));
    }

    static Map<Integer, List<String>> groupDistinct(List<CredentialCode> codes) {
        Map<Integer, LinkedHashSet<String>> grouped = new HashMap<>();
        for (CredentialCode code : codes) {
            if (code.code() != null) {
                grouped.computeIfAbsent(code.credentialId(), k -> new LinkedHashSet<>()).add(code.code());
            }
        }
        Map<Integer, List<String>> result = new HashMap<>();
        grouped.forEach((id, set) -> result.put(id, List.copyOf(set)));
        return result;
    }

    /** One line instead of a stack trace: a missing table (legacy migration not applied) repeats on every search. */
    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
