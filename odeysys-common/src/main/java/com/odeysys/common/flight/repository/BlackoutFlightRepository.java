package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.BlackoutPlace;
import com.odeysys.common.flight.model.BlackoutRule;
import com.odeysys.common.jdbc.JdbcTimes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the active blacklisted flights ({@code TT_TS_BLACKLIST_FLIGHTS} with its airport, country and POS tables)
 * for {@link com.odeysys.common.flight.service.BlackoutFlightFilter}.
 */
@Repository
@RequiredArgsConstructor
public class BlackoutFlightRepository {

    private final JdbcClient jdbc;

    public List<BlackoutRule> activeRules() {
        record Row(int id, String airline, String flightNo, LocalDateTime from, LocalDateTime to, boolean byCountry) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT b.BOFLIGHT_ID, COALESCE(a.AIRLINE_CODE, ''), b.FLIGHT_NO, b.VALID_FROM, b.VALID_TO,
                               b.IS_COUNTRY_SELECTED
                        FROM TT_TS_BLACKLIST_FLIGHTS b LEFT JOIN TT_TS_AIRLINES a ON a.CONTENT_ID = b.AIRLINE_ID
                        WHERE b.STATUS = 1 AND b.APPROVAL_STATUS = 1
                        ORDER BY b.LAST_MOD_TIME DESC""")
                .query((rs, n) -> new Row(rs.getInt(1), rs.getString(2), rs.getString(3),
                        JdbcTimes.localDateTime(rs, 4), JdbcTimes.localDateTime(rs, 5), rs.getInt(6) == 1))
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = rows.stream().map(Row::id).toList();
        Map<Integer, List<BlackoutPlace>> airports = new HashMap<>();
        jdbc.sql("""
                        SELECT ba.BOFLIGHT_ID, ad.AIRPORT_CODE, ba.IS_SOURCE
                        FROM TT_TS_BLACKLIST_FLIGHT_AIRPORT ba
                        LEFT JOIN TT_AIRPORT_DETAILS ad ON CAST(ad.AIRPORT_ID AS CHAR) = ba.AIRPORT_ID
                        WHERE ba.BOFLIGHT_ID IN (:ids)""")
                .param("ids", ids)
                .query((rs, n) -> airports.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new BlackoutPlace(rs.getString(2), rs.getInt(3) == 0)))
                .list();
        Map<Integer, List<BlackoutPlace>> countries = new HashMap<>();
        jdbc.sql("SELECT BOFLIGHT_ID, COUNTRY_ID, IS_SOURCE FROM TT_TS_BLACKLIST_FLIGHT_COUNTRY WHERE BOFLIGHT_ID IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> countries.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>())
                        .add(new BlackoutPlace(String.valueOf(rs.getInt(2)), rs.getInt(3) == 0)))
                .list();
        Map<Integer, List<String>> pos = new HashMap<>();
        jdbc.sql("SELECT BOFLIGHT_ID, POS_ID FROM TT_TS_BLACKLIST_FLIGHT_COUNTRY_POS WHERE BOFLIGHT_ID IN (:ids)")
                .param("ids", ids)
                .query((rs, n) -> pos.computeIfAbsent(rs.getInt(1), k -> new ArrayList<>()).add(rs.getString(2)))
                .list();
        return rows.stream().map(row -> new BlackoutRule(row.airline(), flightNumbers(row.flightNo()), row.from(),
                row.to(), row.byCountry(), row.byCountry() ? countries.getOrDefault(row.id(), List.of())
                : airports.getOrDefault(row.id(), List.of()), pos.getOrDefault(row.id(), List.of()))).toList();
    }

    /** Legacy: a comma list is split and trimmed (blanks skipped); a single value is kept untrimmed. */
    public static List<String> flightNumbers(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        if (!value.contains(",")) {
            return List.of(value);
        }
        return Arrays.stream(value.split(",")).filter(v -> !v.isEmpty()).map(String::trim).toList();
    }
}
