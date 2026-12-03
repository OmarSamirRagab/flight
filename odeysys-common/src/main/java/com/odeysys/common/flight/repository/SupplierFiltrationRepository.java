package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.AirportCredentialRow;
import com.odeysys.common.flight.model.CredentialRouteRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Supplier credential rules applied before a search (legacy {@code AirportService.getAirportSupplierCredentialMap} and
 * {@code SupplierCredentialService.fetchRouteRuleEntitiesByCredentialIds} / {@code fetchAirlineRuleEntitiesByCredentialIds}).
 */
@Repository
@RequiredArgsConstructor
public class SupplierFiltrationRepository {

    private final JdbcClient jdbc;

    /** Airport white/blacklist rows of the searched airports, one query per search. */
    public List<AirportCredentialRow> airportCredentials(Collection<String> airportCodes) {
        if (airportCodes.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT AD.AIRPORT_CODE, ASC_TBL.SUPPLIER_CRED_ID,
                               CASE WHEN AD.HAS_WHITELIST_SC = 0 AND AD.HAS_BLACKLIST_SC = 0 THEN 0
                                    WHEN AD.HAS_WHITELIST_SC = 1 AND AD.HAS_BLACKLIST_SC = 0 THEN 1
                                    WHEN AD.HAS_WHITELIST_SC = 0 AND AD.HAS_BLACKLIST_SC = 1 THEN 2 END
                        FROM TT_AIRPORT_DETAILS AD
                        LEFT JOIN TT_TS_AIRPORT_SUPPLIER_CREDENTIALS ASC_TBL ON AD.AIRPORT_ID = ASC_TBL.AIRPORT_ID
                        WHERE AD.AIRPORT_CODE IN (:codes)""")
                .param("codes", List.copyOf(airportCodes))
                .query((rs, n) -> new AirportCredentialRow(rs.getString(1), (Integer) rs.getObject(2),
                        rs.getObject(3) == null ? null : rs.getInt(3)))
                .list();
    }

    public List<CredentialRouteRule> credentialRoutes(Collection<Integer> credentialIds) {
        if (credentialIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT CREDENTIAL_ID, IS_BLACKLIST, ORIGIN, DESTINATION
                        FROM TT_TS_SUPPLIER_CREDENTIAL_ROUTES
                        WHERE CREDENTIAL_ID IN (:ids)
                        ORDER BY ID""")
                .param("ids", List.copyOf(credentialIds))
                .query((rs, n) -> new CredentialRouteRule(rs.getInt(1), rs.getInt(2) == 1, rs.getString(3),
                        rs.getString(4)))
                .list();
    }

    /** Credentials among {@code credentialIds} that have airline rules ({@code TT_TS_SUPPLIER_CREDENTIAL_AIRLINES}). */
    public Set<Integer> credentialsWithAirlines(Collection<Integer> credentialIds) {
        if (credentialIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT DISTINCT CREDENTIAL_ID FROM TT_TS_SUPPLIER_CREDENTIAL_AIRLINES
                        WHERE CREDENTIAL_ID IN (:ids)""")
                .param("ids", List.copyOf(credentialIds))
                .query((rs, n) -> rs.getInt(1))
                .list());
    }
}
