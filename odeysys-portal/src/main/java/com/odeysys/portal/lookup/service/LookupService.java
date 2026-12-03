package com.odeysys.portal.lookup.service;

import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.portal.lookup.dto.AirlineDto;
import com.odeysys.portal.lookup.dto.ResultDto;
import com.odeysys.portal.lookup.dto.SettingDto;
import com.odeysys.portal.lookup.repository.LookupRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Reference data for forms (countries, states, cities, airlines, terms, UI settings). Ported from legacy
 * {@code CountryCommonApplicationService}, {@code GeoLocationService}, {@code AirlineService},
 * {@code SupplierService}/{@code FlightWSService} and {@code SystemSettingService}. Legacy read some of these through
 * Redis caches holding JDK-serialized objects of its own classes; this app reads the database directly instead of
 * sharing those caches.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LookupService {

    /**
     * Settings the portal frontend reads through {@code GET /v2/settings/{key}}. Legacy answered any key, exposing
     * every system setting to every agent; other keys are now answered as if they did not exist.
     */
    static final Set<String> PUBLIC_SETTINGS = Set.of("Up-Selling");

    private final LookupRepository repository;
    private final SystemSettingService settings;

    /** Active, approved countries by name. */
    public List<ResultDto> countries() {
        return repository.findCountries();
    }

    /** Active states of a country; like legacy, a country id of 0 or less returns every active state. */
    public List<ResultDto> states(int countryId) {
        return repository.findStates(countryId);
    }

    /** Active cities of a state; like legacy, a state id of 0 or less returns every active city. */
    public List<ResultDto> cities(int stateId) {
        return repository.findCities(stateId);
    }

    /**
     * All airlines by name. Legacy filled its cache from the same unfiltered query (no status filter) and returned an
     * empty list on the very first call after the cache expired; this always returns the list.
     */
    public List<AirlineDto> airlines() {
        return repository.findAirlines();
    }

    /**
     * Latest active, approved terms text of a supplier for a terms event ({@code pageType}). Unknown supplier: the
     * legacy error message, which the caller answers with 400.
     */
    public String flightTerms(String supplierName, int pageType) {
        List<Integer> supplierIds = repository.findSupplierIds(supplierName);
        if (supplierIds.size() != 1) {
            throw new UnknownSupplierException("there is no retrieved supplier ID, Supplier name:" + supplierName);
        }
        try {
            return repository.findFlightTerms(supplierIds.get(0), pageType);
        } catch (RuntimeException e) {
            log.error("[LookupService][flightTerms] supplier {}", supplierName, e);
            return "";
        }
    }

    public static class UnknownSupplierException extends RuntimeException {
        public UnknownSupplierException(String message) {
            super(message);
        }
    }

    /** One UI setting; an unknown or non-public key is answered without {@code actionValue}, like legacy. */
    public SettingDto setting(String actionKey) {
        Optional<String> value = PUBLIC_SETTINGS.contains(actionKey) ? settings.getValue(actionKey) : Optional.empty();
        return new SettingDto(0, null, actionKey, value.orElse(null));
    }
}
