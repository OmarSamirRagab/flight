package com.odeysys.portal.flight.search;

import com.odeysys.portal.flight.search.FlightSearchDtos.FlightWidgetAirport;
import com.odeysys.portal.flight.search.FlightSearchDtos.PreferAirline;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Airport and airline lookups of the flight search page. Legacy built these queries by concatenating the user's
 * text into SQL; here every value is a bound parameter and LIKE wildcards in the input are escaped.
 */
@Service
@RequiredArgsConstructor
public class FlightLookupService {

    /** Legacy {@code OrganizationService.ALLOWED_CHARS}. */
    private static final Pattern ALLOWED = Pattern.compile("[a-zA-Z0-9()\\-_'/,. ]+");

    private final JdbcClient jdbc;

    /**
     * Legacy {@code searchParticularAirport}: active approved airports whose code, name, country or city contains
     * the text, minus those restricted for the agency's country, newest first. Fewer than three characters
     * (spaces ignored) or other characters than legacy allowed: empty list.
     */
    public List<FlightWidgetAirport> airports(String search, int countryId) {
        if (search == null || !ALLOWED.matcher(search).matches() || search.replaceAll("\\s", "").length() < 3) {
            return List.of();
        }
        String like = "%" + escapeLike(search.toUpperCase(Locale.ROOT)) + "%";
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

    /** Legacy {@code newPreferredAirline}: active approved airlines by name; {@code includeLcc = 0} drops LCCs. */
    public List<PreferAirline> preferredAirlines(String airlineName, int includeLcc) {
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

    public record AirportName(String airportName, String cityName) {
    }

    /** Airport and city names by airport code, for the segments of a search. */
    public Map<String, AirportName> airportNames(Collection<String> codes) {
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

    /** Airline names by code (active rows first). */
    public Map<String, String> airlineNames(Collection<String> codes) {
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
