package com.odeysys.portal.lookup;

import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.portal.lookup.LookupDtos.AirlineDto;
import com.odeysys.portal.lookup.LookupDtos.ResultDto;
import com.odeysys.portal.lookup.LookupDtos.SettingDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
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

    private final JdbcClient jdbc;
    private final SystemSettingService settings;

    /** Active, approved countries by name. */
    public List<ResultDto> countries() {
        return jdbc.sql("""
                        SELECT COUNTRY_ID, COUNTRY_NAME, COUNTRY_CODE FROM TT_COUNTRY
                        WHERE STATUS = 1 AND APPROVAL_STATUS = 1 ORDER BY COUNTRY_NAME ASC""")
                .query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    /** Active states of a country; like legacy, a country id of 0 or less returns every active state. */
    public List<ResultDto> states(int countryId) {
        String sql = "SELECT STATE_ID, STATE_NAME FROM TT_STATE WHERE STATUS = 1"
                + (countryId > 0 ? " AND COUNTRY_ID = ?" : "") + " ORDER BY STATE_NAME";
        JdbcClient.StatementSpec statement = jdbc.sql(sql);
        if (countryId > 0) {
            statement = statement.param(countryId);
        }
        return statement.query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), null)).list();
    }

    /** Active cities of a state; like legacy, a state id of 0 or less returns every active city. */
    public List<ResultDto> cities(int stateId) {
        String sql = "SELECT CITY_ID, CITY_NAME FROM TT_CITY WHERE STATUS = 1"
                + (stateId > 0 ? " AND STATE_ID = ?" : "") + " ORDER BY CITY_NAME";
        JdbcClient.StatementSpec statement = jdbc.sql(sql);
        if (stateId > 0) {
            statement = statement.param(stateId);
        }
        return statement.query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), null)).list();
    }

    /**
     * All airlines by name. Legacy filled its cache from the same unfiltered query (no status filter) and returned an
     * empty list on the very first call after the cache expired; this always returns the list.
     */
    public List<AirlineDto> airlines() {
        return jdbc.sql("SELECT CONTENT_ID, AIRLINE_NAME FROM TT_TS_AIRLINES ORDER BY AIRLINE_NAME ASC")
                .query((rs, i) -> new AirlineDto(rs.getInt(1), rs.getString(2), null))
                .list();
    }

    /**
     * Latest active, approved terms text of a supplier for a terms event ({@code pageType}). Unknown supplier: the
     * legacy error message, which the caller answers with 400.
     */
    public String flightTerms(String supplierName, int pageType) {
        List<Integer> supplierIds = jdbc.sql("SELECT SUPPLIER_ID FROM TT_TS_SUPPLIER WHERE SUPPLIER_NAME = ?")
                .param(supplierName)
                .query(Integer.class)
                .list();
        if (supplierIds.size() != 1) {
            throw new UnknownSupplierException("there is no retrieved supplier ID, Supplier name:" + supplierName);
        }
        try {
            return jdbc.sql("""
                            SELECT term.DESCRIPTION FROM TT_TS_TERM_AND_CONDITION AS term
                            JOIN TT_TS_TNC_EVENT AS event ON event.TNC_ID = term.TNC_ID
                            WHERE term.SUPPLIER_ID = ? AND event.TNC_EVENT_ID = ? AND STATUS = 1 AND APPROVAL_STATUS = 1
                            ORDER BY term.CREATION_TIME DESC LIMIT 1""")
                    .params(supplierIds.get(0), pageType)
                    .query(String.class)
                    .optional().orElse("");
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
