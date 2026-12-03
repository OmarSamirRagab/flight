package com.odeysys.portal.financial.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** SQL of the agency wallet details and payment methods. */
@Repository
@RequiredArgsConstructor
public class FinancialRepository {

    private final JdbcClient jdbc;

    public record FinancialRow(BigDecimal wallet, BigDecimal creditBalance, BigDecimal creditLimit, BigDecimal topUp,
                               BigDecimal reachPercentage, BigDecimal outstanding, BigDecimal topUpReverse,
                               Integer creditTerms, Integer warningPrompt, boolean blocked, LocalDate creditTermsDate,
                               BigDecimal threshold, Integer creditAgency) {
    }

    public record PaymentModeRow(int id, String name, int throughGateway, Integer usageScope) {
    }

    /** The organization's {@code TT_ORG_FIN_DETAIL} row; null when none. */
    public FinancialRow findFinancialRow(String organization) {
        return jdbc.sql("""
                        SELECT WALLET_AMOUNT, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT, TOPUP_BALANCE, REACHING_PERCENTAGE,
                               ODEYSYS_OS, TOPUP_REVERSE, CREDIT_TERMS, WARNING_PROMT, IS_BLOCKED, CREDIT_TERMS_DATE,
                               ODEYSYS_OS_THRESHOLD, CREDIT_AGENCY
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ?""")
                .param(organization)
                .query((rs, i) -> {
                    Date termsDate = rs.getDate(11);
                    return new FinancialRow(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
                            rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                            (Integer) rs.getObject(8, Integer.class), (Integer) rs.getObject(9, Integer.class),
                            rs.getBoolean(10), termsDate == null ? null : termsDate.toLocalDate(), rs.getBigDecimal(12),
                            (Integer) rs.getObject(13, Integer.class));
                })
                .list().stream().findFirst().orElse(null);
    }

    public void blockWallet(String organization) {
        jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 1 WHERE ORGANIZATION_ID = ?").param(organization).update();
    }

    /** {@code TT_TS_AGENT_STAFF.CREDIT_LIMIT} (a percentage, as text) of the agent. */
    public Optional<String> findAgentCreditLimit(int userId) {
        return jdbc.sql("SELECT CREDIT_LIMIT FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?").param(userId)
                .query(String.class).list().stream().findFirst();
    }

    /** The organization's active payment modes with its usage scope. */
    public List<PaymentModeRow> findPaymentModes(String organization) {
        return jdbc.sql("""
                        SELECT ttpm.PAYMENT_MODE_ID, ttpm.PAYMENT_MODE_NAME, ttpm.THROUGH_PG, topo.USAGE_SCOPE
                        FROM TT_TS_PAYMENT_MODE ttpm
                        JOIN TT_ORG_PAYMENT_OPTION topo ON topo.PAYMENT_OPTION = ttpm.PAYMENT_MODE_ID
                        WHERE topo.ORGANIZATION_ID = ? AND ttpm.STATUS = 1""")
                .param(organization)
                .query((rs, i) -> new PaymentModeRow(rs.getInt(1), rs.getString(2), rs.getInt(3),
                        (Integer) rs.getObject(4, Integer.class)))
                .list();
    }
}
