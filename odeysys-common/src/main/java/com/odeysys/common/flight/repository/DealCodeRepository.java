package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.AirportRef;
import com.odeysys.common.flight.model.DealCodeRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GDS deal codes ({@code TT_TS_GDS_DEALCODE} with its country and airport tables): port of the legacy deal code search
 * query ({@code GDSDealCodeModel}), with bound parameters where legacy concatenated strings.
 */
@Repository
@RequiredArgsConstructor
public class DealCodeRepository {

    private final JdbcClient jdbc;

    /** A SQL condition with its named parameters. */
    record Condition(String sql, Map<String, Object> params) {
    }

    /**
     * {@code ((d.SUPPLIER_ID = :s0 AND d.CREDENTIAL_ID IN (:c0)) OR ...) AND }, or no condition when the map is empty
     * (legacy then did not filter by supplier at all).
     */
    static Condition supplierCondition(Map<Integer, ? extends Collection<Integer>> credentialsBySupplier) {
        if (credentialsBySupplier.isEmpty()) {
            return new Condition("", Map.of());
        }
        List<String> parts = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        int i = 0;
        for (Map.Entry<Integer, ? extends Collection<Integer>> entry : credentialsBySupplier.entrySet()) {
            parts.add("(d.SUPPLIER_ID = :s" + i + " AND d.CREDENTIAL_ID IN (:c" + i + "))");
            params.put("s" + i, entry.getKey());
            params.put("c" + i, List.copyOf(entry.getValue()));
            i++;
        }
        return new Condition("(" + String.join(" OR ", parts) + ") AND ", params);
    }

    /**
     * Active approved deal codes valid for sale at {@code now} and for travel on {@code travelDate} (00:00), latest
     * change first.
     *
     * @param credentialsBySupplier GDS search credentials by supplier id; empty = every supplier
     */
    public List<DealCodeRule> findActive(Map<Integer, ? extends Collection<Integer>> credentialsBySupplier,
                                         LocalDate travelDate, LocalDateTime now) {
        record Row(int dealId, int credentialId, String code, Integer countrySelected) {
        }
        Condition supplier = supplierCondition(credentialsBySupplier);
        Map<String, Object> params = new HashMap<>(supplier.params());
        params.put("travelDate", travelDate.atStartOfDay());
        params.put("now", now);
        List<Row> rows = jdbc.sql("""
                        SELECT d.DEAL_ID, d.CREDENTIAL_ID, d.DEALCODE, d.IS_COUNTRY_SELECTED
                        FROM TT_TS_GDS_DEALCODE d
                        WHERE %s:travelDate BETWEEN d.TRAVEL_VALID_FROM AND d.TRAVEL_VALID_TO
                          AND :now BETWEEN d.SALES_VALID_FROM AND d.SALES_VALID_TO
                          AND d.STATUS = 1 AND d.APPROVAL_STATUS = 1
                        ORDER BY d.LAST_MOD_TIME DESC""".formatted(supplier.sql()))
                .params(params)
                .query((rs, n) -> new Row(rs.getInt(1), rs.getInt(2), rs.getString(3),
                        rs.getObject(4) == null ? null : rs.getInt(4)))
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = rows.stream().map(Row::dealId).distinct().toList();
        Map<Integer, List<DealCodeRule.Place>> countries = new HashMap<>();
        jdbc.sql("SELECT DEAL_ID, COUNTRY_ID, IS_SOURCE FROM TT_TS_GDS_DEALCODE_COUNTRY WHERE DEAL_ID IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> countries.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new DealCodeRule.Place(rs.getInt(2), rs.getInt(3) == 0, false)))
                .list();
        Map<Integer, List<DealCodeRule.Place>> airports = new HashMap<>();
        jdbc.sql("""
                        SELECT DEAL_ID, AIRPORT_ID, IS_SOURCE, IS_BLACKLIST
                        FROM TT_TS_GDS_DEALCODE_AIRPORT WHERE DEAL_ID IN (:ids)""")
                .param("ids", ids)
                .query((rs, n) -> airports.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new DealCodeRule.Place(rs.getInt(2), rs.getInt(3) == 0, rs.getInt(4) == 1)))
                .list();
        return rows.stream().map(row -> new DealCodeRule(row.dealId(), row.credentialId(), row.code(),
                row.countrySelected(), countries.getOrDefault(row.dealId(), List.of()),
                airports.getOrDefault(row.dealId(), List.of()))).toList();
    }

    /** Airport and country ids of the searched airports; the lowest {@code AIRPORT_ID} wins for a repeated code. */
    public Map<String, AirportRef> airports(Set<String> airportCodes) {
        Map<String, AirportRef> byCode = new HashMap<>();
        if (airportCodes.isEmpty()) {
            return byCode;
        }
        jdbc.sql("""
                        SELECT AIRPORT_CODE, AIRPORT_ID, COUNTRY_ID FROM TT_AIRPORT_DETAILS
                        WHERE AIRPORT_CODE IN (:codes) ORDER BY AIRPORT_ID""")
                .param("codes", List.copyOf(airportCodes))
                .query((rs, n) -> byCode.putIfAbsent(rs.getString(1), new AirportRef(rs.getString(1), rs.getInt(2),
                        rs.getObject(3) == null ? null : rs.getInt(3))))
                .list();
        return byCode;
    }
}
