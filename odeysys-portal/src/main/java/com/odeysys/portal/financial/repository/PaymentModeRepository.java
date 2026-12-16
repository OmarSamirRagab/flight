package com.odeysys.portal.financial.repository;

import com.odeysys.portal.financial.model.PaymentMode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** SQL of the payment modes an organization may use (legacy FETCH_ALL_ACTIVE_PAYMENT_MODES_FOR_ORGANIZATION). */
@Repository
@RequiredArgsConstructor
public class PaymentModeRepository {

    private final JdbcClient jdbc;

    /** The organization's active payment modes with their usage, charge and currency settings, by mode id. */
    public List<PaymentMode> findActive(String organization) {
        return jdbc.sql("""
                        SELECT ttpm.PAYMENT_MODE_ID, ttpm.PAYMENT_MODE_NAME, ttpm.THROUGH_PG, topo.USAGE_SCOPE,
                               ttpm.USAGE_SCOPE, topo.SURCHARGE_PERCENT, ttpm.SURCHARGE_PERCENT,
                               IF(ttpm.SUPPORTS_ALL_CURRENCIES = 1, NULL, COALESCE((SELECT GROUP_CONCAT(pmc.CURRENCY_CODE)
                                   FROM TT_TS_PAYMENT_MODE_CURRENCY pmc
                                   WHERE pmc.PAYMENT_MODE_ID = ttpm.PAYMENT_MODE_ID), ''))
                        FROM TT_TS_PAYMENT_MODE ttpm
                        JOIN TT_ORG_PAYMENT_OPTION topo ON topo.PAYMENT_OPTION = ttpm.PAYMENT_MODE_ID
                        WHERE topo.ORGANIZATION_ID = ? AND ttpm.STATUS = 1
                        ORDER BY ttpm.PAYMENT_MODE_ID""")
                .param(organization)
                .query((rs, i) -> new PaymentMode(rs.getInt(1), rs.getString(2), rs.getInt(3) == 1,
                        rs.getObject(4, Integer.class), rs.getObject(5, Integer.class), rs.getBigDecimal(6),
                        rs.getBigDecimal(7), rs.getString(8)))
                .list();
    }
}
