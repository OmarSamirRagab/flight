package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Lookups of the passenger step: airport countries and the organization phone. */
@Repository
@RequiredArgsConstructor
public class PassengerStepRepository {

    private final JdbcClient jdbc;

    /** Country of an airport: {@code TT_AIRPORT_DETAILS.COUNTRY_ID} and its {@code TT_COUNTRY.COUNTRY_CODE}. */
    public record AirportCountry(Integer countryId, String countryCode) {
    }

    /** By airport code; the lowest {@code AIRPORT_ID} wins for a repeated code (as {@code DealCodeRepository}). */
    public Map<String, AirportCountry> airportCountries(Set<String> airportCodes) {
        Map<String, AirportCountry> byCode = new HashMap<>();
        if (airportCodes.isEmpty()) {
            return byCode;
        }
        jdbc.sql("""
                        SELECT a.AIRPORT_CODE, a.COUNTRY_ID, c.COUNTRY_CODE FROM TT_AIRPORT_DETAILS a
                        LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = a.COUNTRY_ID
                        WHERE a.AIRPORT_CODE IN (:codes) ORDER BY a.AIRPORT_ID""")
                .param("codes", List.copyOf(airportCodes))
                .query((rs, n) -> byCode.putIfAbsent(rs.getString(1), new AirportCountry(
                        rs.getObject(2) == null ? null : rs.getInt(2), rs.getString(3))))
                .list();
        return byCode;
    }

    /** {@code TT_ORGANIZATION.PHONE} (legacy {@code MyBookingService.fetchAgencyId(...).getPhone()}). */
    public Optional<String> findOrganizationPhone(String organizationId) {
        return jdbc.sql("SELECT PHONE FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                .param(organizationId).query((rs, i) -> Optional.ofNullable(rs.getString(1))).list().stream()
                .findFirst().flatMap(phone -> phone);
    }
}
