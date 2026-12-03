package com.odeysys.portal.flight.repository;

import com.odeysys.portal.flight.dto.FlightWidgetAirport;
import com.odeysys.portal.flight.dto.PreferAirline;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL of the airport and airline lookups of the flight search page. Every value is a bound parameter and LIKE
 * wildcards in the input are escaped (legacy concatenated the user's text into SQL).
 */
@Repository
@RequiredArgsConstructor
public class FlightLookupRepository {

    private final JdbcClient jdbc;

    public record AirportName(String airportName, String cityName) {
    }

    /**
     * Active approved airports whose code, name, country or city contains {@code text}, minus those restricted for
     * the country, newest first.
     */
    public List<FlightWidgetAirport> findAirports(String text, int countryId) {
        String like = "%" + escapeLike(text) + "%";
        return jdbc.sql("""
                        SELECT a.AIRPORT_ID, a.AIRPORT_CODE, a.AIRPORT_NAME, co.COUNTRY_NAME, ci.CITY_NAME
                        FROM TT_AIRPORT_DETAILS a
                        JOIN TT_CITY ci ON ci.CITY_ID = a.CITY_ID
                        JOIN TT_COUNTRY co ON co.COUNTRY_ID = a.COUNTRY_ID
                        WHERE (a.AIRPORT_CODE LIKE ? OR a.AIRPORT_NAME LIKE ? OR co.COUNTRY_NAME LIKE ?
                               OR ci.CITY_NAME LIKE ?)
                          AND a.STATUS = 1 AND a.APPROVAL_STATUS = 1
                          AND a.AIRPORT_ID NOT IN (SELECT r.AIRPORT_ID FROM TT_RESTRICTED_AIRP_COUNTRY r
                                                   WHERE r.COUNTRY_ID = ?)
                        ORDER BY a.LAST_MOD_TIME DESC""")
                .params(like, like, like, like, countryId)
                .query((rs, n) -> new FlightWidgetAirport(rs.getInt(1), rs.getString(3), rs.getString(2),
                        rs.getString(3) + " (" + rs.getString(2) + ")", rs.getString(5), rs.getString(4)))
                .list();
    }

    /** Active approved airlines whose name contains {@code airlineName} (all when null); {@code includeLcc = 0} drops LCCs. */
    public List<PreferAirline> findAirlines(String airlineName, int includeLcc) {
        StringBuilder sql = new StringBuilder("""
                SELECT am.AIRLINE_CODE, am.AIRLINE_NAME FROM TT_TS_AIRLINES am
                WHERE am.STATUS = 1 AND am.APPROVAL_STATUS = 1""");
        List<Object> params = new ArrayList<>();
        if (airlineName != null) {
            sql.append(" AND am.AIRLINE_NAME LIKE ?");
            params.add("%" + escapeLike(airlineName) + "%");
        }
        if (includeLcc == 0) {
            sql.append(" AND am.AIRLINE_TYPE != 0");
        }
        return jdbc.sql(sql.toString()).params(params)
                .query((rs, n) -> new PreferAirline(rs.getString(1), rs.getString(2)))
                .list();
    }

    /** Airport and city names by airport code (active, most recent rows first); empty for no codes. */
    public Map<String, AirportName> findAirportNames(Collection<String> codes) {
        Map<String, AirportName> names = new HashMap<>();
        if (codes.isEmpty()) {
            return names;
        }
        jdbc.sql("""
                        SELECT a.AIRPORT_CODE, a.AIRPORT_NAME, ci.CITY_NAME
                        FROM TT_AIRPORT_DETAILS a LEFT JOIN TT_CITY ci ON ci.CITY_ID = a.CITY_ID
                        WHERE a.AIRPORT_CODE IN (:codes)
                        ORDER BY a.STATUS DESC, a.LAST_MOD_TIME DESC""")
                .param("codes", List.copyOf(codes))
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3)})
                .list()
                .forEach(row -> names.putIfAbsent(row[0], new AirportName(row[1], row[2])));
        return names;
    }

    /** Airline names by code (active rows first); empty for no codes. */
    public Map<String, String> findAirlineNames(Collection<String> codes) {
        Map<String, String> names = new HashMap<>();
        if (codes.isEmpty()) {
            return names;
        }
        jdbc.sql("""
                        SELECT AIRLINE_CODE, AIRLINE_NAME FROM TT_TS_AIRLINES
                        WHERE AIRLINE_CODE IN (:codes)
                        ORDER BY STATUS DESC, LAST_MOD_TIME DESC""")
                .param("codes", List.copyOf(codes))
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2)})
                .list()
                .forEach(row -> names.putIfAbsent(row[0], row[1]));
        return names;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
