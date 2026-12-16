package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

/** The charge rules the back office enters per supplier, airline and country ({@code TT_TS_FARE_RULE}). */
@Repository
@RequiredArgsConstructor
public class ChargeRuleRepository {

    private final JdbcClient jdbc;

    public record ChargeRule(String name, String description) {
    }

    /**
     * Legacy {@code QueryConstant.FETCH_FARE_RULE} with the conditions of {@code FlightRestDaoImpl.searchFareRuleMaster}.
     * Legacy quirk kept: one matching country is enough (origin as source, or destination as destination).
     */
    public List<ChargeRule> find(int supplierId, String airlineCode, int originCountryId, int destinationCountryId,
                                 LocalDate departure, LocalDate arrival) {
        return jdbc.sql("""
                        SELECT a.CHARGE_NAME, a.CHARGE_DESC FROM TT_TS_FARE_RULE a
                        WHERE a.SUPPLIER_ID = :supplier AND a.STATUS = 1
                        AND a.VALID_FROM <= :departure AND a.VALID_TO >= :arrival
                        AND EXISTS (SELECT 1 FROM TT_TS_FARE_RULE_COUNTRY c WHERE c.FARE_RULE_ID = a.FARE_RULE_ID
                            AND ((c.COUNTRY_ID = :origin AND c.IS_SOURCE = 0)
                                OR (c.COUNTRY_ID = :destination AND c.IS_SOURCE = 1)))
                        AND EXISTS (SELECT 1 FROM TT_TS_FARE_RULE_AIRLINES air WHERE air.FARE_RULE_ID = a.FARE_RULE_ID
                            AND air.AIRLINE_ID = (SELECT MIN(l.CONTENT_ID) FROM TT_TS_AIRLINES l
                                WHERE l.AIRLINE_CODE = :airline))
                        ORDER BY a.FARE_RULE_ID""")
                .param("supplier", supplierId).param("airline", airlineCode)
                .param("origin", originCountryId).param("destination", destinationCountryId)
                .param("departure", departure).param("arrival", arrival)
                .query((rs, i) -> new ChargeRule(rs.getString(1), rs.getString(2))).list();
    }
}
