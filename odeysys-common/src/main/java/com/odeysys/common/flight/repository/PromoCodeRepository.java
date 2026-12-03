package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.AirportRoute;
import com.odeysys.common.flight.model.CredentialCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Admin LCC promo codes ({@code TT_TS_LCC_PROMO_CODE}, legacy {@code PromoCodeDAO.getApplicablePromoCodes}). */
@Repository
@RequiredArgsConstructor
public class PromoCodeRepository {

    private final JdbcClient jdbc;

    /** {@code (r.ORIGIN IN ('-11', :o0) AND r.DESTINATION IN ('-11', :d0)) OR ...}, one term per route. */
    static String routeCondition(int routeCount) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < routeCount; i++) {
            parts.add("(r.ORIGIN IN ('-11', :o" + i + ") AND r.DESTINATION IN ('-11', :d" + i + "))");
        }
        return String.join(" OR ", parts);
    }

    /**
     * Active promo codes of the credentials on sale at {@code now} and valid for travel on {@code travelDate} (00:00)
     * that have a route matching one of {@code routes} ("-11" = any airport), in {@code PROMO_CODE_ID} order.
     */
    public List<CredentialCode> findApplicable(Collection<Integer> credentialIds, List<AirportRoute> routes,
                                               LocalDateTime now, LocalDate travelDate) {
        if (credentialIds.isEmpty() || routes.isEmpty()) {
            return List.of();
        }
        Map<String, Object> params = new HashMap<>();
        params.put("ids", List.copyOf(credentialIds));
        params.put("now", now);
        params.put("travelDate", travelDate.atStartOfDay());
        for (int i = 0; i < routes.size(); i++) {
            params.put("o" + i, routes.get(i).origin());
            params.put("d" + i, routes.get(i).destination());
        }
        return jdbc.sql("""
                        SELECT p.CREDENTIAL_ID, p.PROMO_CODE
                        FROM TT_TS_LCC_PROMO_CODE p
                        WHERE p.STATUS = 1 AND p.CREDENTIAL_ID IN (:ids)
                          AND :now BETWEEN p.SALES_VALID_FROM AND p.SALES_VALID_TO
                          AND :travelDate BETWEEN p.TRAVEL_VALID_FROM AND p.TRAVEL_VALID_TO
                          AND EXISTS (SELECT 1 FROM TT_TS_LCC_PROMO_CODE_ROUTES r
                                      WHERE r.PROMO_CODE_ID = p.PROMO_CODE_ID AND (%s))
                        ORDER BY p.PROMO_CODE_ID""".formatted(routeCondition(routes.size())))
                .params(params)
                .query((rs, n) -> new CredentialCode(rs.getInt(1), rs.getString(2)))
                .list();
    }
}
