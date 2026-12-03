package com.odeysys.portal.topup.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** SQL of {@code GET /v2/topUp}: wallet figures, top-up payment methods and the user's last top-ups. */
@Repository
@RequiredArgsConstructor
public class TopUpBalanceRepository {

    private final JdbcClient jdbc;

    public record FinRow(double topUp, double wallet, double creditBalance, double outstanding, double topUpReverse,
                         Double topUpLimit, double creditLimit, Integer creditTerms, LocalDate creditTermsDate,
                         Double reachPercentage, Integer warningPrompt, Integer creditAgency, boolean blocked,
                         double threshold) {
    }

    public record PaymentModeRow(int id, String name, int throughGateway, Integer scope) {
    }

    /** One of the last top-ups with the raw legacy mode / verified / finance status columns. */
    public record LatestTopUpRow(String id, BigDecimal amount, String date, String paymentMode, String verified,
                                 int financeStatus) {
    }

    /** The agency's {@code TT_ORG_FIN_DETAIL} row; empty when none. */
    public Optional<FinRow> findFinancialRow(String agencyCode) {
        return jdbc.sql("""
                        SELECT TOPUP_BALANCE, WALLET_AMOUNT, CREDIT_LIMIT_BALANCE, ODEYSYS_OS, TOPUP_REVERSE,
                               TOPUP_AMOUNT_LIMIT, CREDIT_LIMIT, CREDIT_TERMS, CREDIT_TERMS_DATE, REACHING_PERCENTAGE,
                               WARNING_PROMT, CREDIT_AGENCY, IS_BLOCKED, ODEYSYS_OS_THRESHOLD
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(agencyCode)
                .query((rs, i) -> {
                    Date termsDate = rs.getDate(9);
                    return new FinRow(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4), rs.getDouble(5),
                            (Double) rs.getObject(6, Double.class), rs.getDouble(7),
                            (Integer) rs.getObject(8, Integer.class), termsDate == null ? null : termsDate.toLocalDate(),
                            (Double) rs.getObject(10, Double.class), (Integer) rs.getObject(11, Integer.class),
                            (Integer) rs.getObject(12, Integer.class), rs.getBoolean(13), rs.getDouble(14));
                })
                .optional();
    }

    public void blockWallet(String agencyCode) {
        jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 1 WHERE ORGANIZATION_ID = ?")
                .param(agencyCode).update();
    }

    /** Sum of the top-ups waiting for approval of {@code owner}: an agent id when {@code ownOnly}, else an agency code. */
    public Double sumPendingDeposits(boolean ownOnly, String owner) {
        return jdbc.sql("""
                        SELECT SUM(tp.AMOUNT) FROM TT_TS_AGENCY_TOPUP tp
                        JOIN ODEYSYS_AGENCY_ADVANCE_CREDIT oa ON tp.TP_REF_NO = oa.RECEIPT_NO
                        WHERE tp.APPROVAL_STATUS = 'P' AND""" + (ownOnly ? " tp.AGENT_ID = ?" : " tp.AGENCY_ID = ?"))
                .param(owner)
                .query(Double.class).optional().orElse(null);
    }

    /** Active payment modes of the agency with their usage scope, by mode id. */
    public List<PaymentModeRow> findPaymentModes(String agencyCode) {
        return jdbc.sql("""
                        SELECT pm.PAYMENT_MODE_ID, pm.PAYMENT_MODE_NAME, pm.THROUGH_PG, po.USAGE_SCOPE
                        FROM TT_ORG_PAYMENT_OPTION po JOIN TT_TS_PAYMENT_MODE pm ON pm.PAYMENT_MODE_ID = po.PAYMENT_OPTION
                        WHERE po.ORGANIZATION_ID = ? AND pm.STATUS = 1 ORDER BY pm.PAYMENT_MODE_ID""")
                .param(agencyCode)
                .query((rs, i) -> new PaymentModeRow(rs.getInt(1), rs.getString(2), rs.getInt(3), (Integer) rs.getObject(4, Integer.class)))
                .list();
    }

    /** Payment gateway mappings of the agency for a payment mode. */
    public Integer countGatewayMappings(String agencyCode, int paymentMode) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_ORG_PAYMENT_METHOD_PG WHERE ORGANIZATION_ID = ? AND PAYMENT_OPTION = ?""")
                .params(agencyCode, paymentMode).query(Integer.class).single();
    }

    /** The user's last five top-ups. */
    public List<LatestTopUpRow> findLatestTopUps(String agentId) {
        return jdbc.sql("""
                        SELECT TA.TP_REF_NO, OA.AMOUNT, DATE_FORMAT(TA.CREATION_TIME, '%d-%m-%Y'), OA.PAYMENT_MODE,
                               OA.VERIFIED, OA.ODEYSYS_STATUS
                        FROM TT_TS_AGENCY_TOPUP TA JOIN ODEYSYS_AGENCY_ADVANCE_CREDIT OA ON TA.TP_REF_NO = OA.RECEIPT_NO
                        WHERE TA.AGENT_ID = ? ORDER BY TA.ID DESC LIMIT 5""")
                .param(agentId)
                .query((rs, i) -> new LatestTopUpRow(rs.getString(1), rs.getBigDecimal(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getInt(6)))
                .list();
    }

    /** {@code TT_TS_AGENT_STAFF.CREDIT_LIMIT} (a percentage, as text) of the agent. */
    public Optional<String> findAgentCreditLimit(int userId) {
        return jdbc.sql("SELECT CREDIT_LIMIT FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?").param(userId)
                .query(String.class).list().stream().findFirst();
    }
}
