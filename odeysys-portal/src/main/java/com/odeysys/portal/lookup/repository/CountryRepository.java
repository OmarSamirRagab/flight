package com.odeysys.portal.lookup.repository;

import com.odeysys.portal.lookup.model.Country;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;

/** {@code TT_COUNTRY} by id. */
@Repository
@RequiredArgsConstructor
public class CountryRepository {

    private final JdbcClient jdbc;

    /** All countries (any status). */
    public Map<Integer, Country> findAll() {
        Map<Integer, Country> countries = new HashMap<>();
        jdbc.sql("SELECT COUNTRY_ID, COUNTRY_NAME, COUNTRY_CODE FROM TT_COUNTRY")
                .query(rs -> {
                    countries.put(rs.getInt(1), new Country(rs.getString(2), rs.getString(3)));
                });
        return countries;
    }
}
