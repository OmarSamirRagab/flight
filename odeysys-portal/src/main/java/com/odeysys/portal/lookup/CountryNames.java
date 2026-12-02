package com.odeysys.portal.lookup;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** Country id → name and code, for responses that show a stored country id as text. */
@Component
@RequiredArgsConstructor
public class CountryNames {

    private final JdbcClient jdbc;

    public record Country(String name, String code) {
    }

    /** All countries (any status: stored ids may point to a country that was deactivated later). */
    public Map<Integer, Country> all() {
        Map<Integer, Country> countries = new HashMap<>();
        jdbc.sql("SELECT COUNTRY_ID, COUNTRY_NAME, COUNTRY_CODE FROM TT_COUNTRY")
                .query(rs -> {
                    countries.put(rs.getInt(1), new Country(rs.getString(2), rs.getString(3)));
                });
        return countries;
    }

    /** {@code "12"} → 12; null for anything not numeric (legacy stored the id as text). */
    public static Integer parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
