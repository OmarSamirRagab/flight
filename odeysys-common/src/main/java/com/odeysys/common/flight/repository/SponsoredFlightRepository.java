package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.SponsoredFlightRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Active sponsored flights of a point of sale (legacy sponsored flight search). */
@Repository
@RequiredArgsConstructor
public class SponsoredFlightRepository {

    private final JdbcClient jdbc;

    /** @param tripTypeCode 1 one way, 2 round trip, 3 multi-city */
    public List<SponsoredFlightRule> activeRules(int countryId, int tripTypeCode) {
        return jdbc.sql("""
                        SELECT p.ROUTE_KEY, al.AIRLINE_CODE, sf.FLIGHT_NO, DATE_FORMAT(sf.VALID_FROM, '%Y-%m-%d'),
                               DATE_FORMAT(sf.VALID_TO, '%Y-%m-%d')
                        FROM TT_TS_SPONSORED_FLIGHT_POS p
                        JOIN TT_TS_SPONSORED_FLIGHTS sf ON sf.SPONSORED_ID = p.SPONSORED_ID
                        JOIN TT_TS_AIRLINES al ON al.CONTENT_ID = sf.AIRLINE_ID
                        WHERE p.COUNTRY_ID = ? AND sf.TRIP_TYPE = ? AND sf.STATUS = 1 AND sf.VALID_TO >= CURDATE()""")
                .params(countryId, tripTypeCode)
                .query((rs, n) -> new SponsoredFlightRule(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)))
                .list();
    }
}
