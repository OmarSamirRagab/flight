package com.odeysys.portal.topup;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.portal.auth.session.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * {@code GET /v2/topUp}: wallet figures, limits, the agency's top-up payment methods and the user's last five
 * top-ups. Port of legacy {@code TopUpAppServiceImpl.getTopUpDetails} / {@code TopupService}. Like legacy, an agency
 * whose credit terms have passed with outstanding above its threshold is blocked here.
 */
@Service
@RequiredArgsConstructor
public class TopUpBalanceService {

    /** Card gateways that charge the surcharge (Banque Misr, Crédit Agricole). */
    static final Set<Integer> SURCHARGED_GATEWAYS = Set.of(14, 16);

    private final JdbcClient jdbc;

    /** Legacy message key {@code payment.surcharge}: card surcharge percentage. */
    @Value("${odeysys.portal.payment.surcharge:0}")
    private double surcharge;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"availableBalance", "topUpBalance", "creditTermsDays", "currentOutstanding",
            "approvedCreditLimit", "pendingAdvanceDeposit"})
    public record WalletDetails(double availableBalance, double topUpBalance, int creditTermsDays,
                                double currentOutstanding, double approvedCreditLimit, double pendingAdvanceDeposit) {
    }

    @JsonPropertyOrder({"id", "surCharge"})
    public record PaymentMethod(int id, double surCharge) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "amount", "date", "mode", "status"})
    public record LatestTransaction(String id, BigDecimal amount, String date, int mode, int status) {
    }

    /** Legacy {@code AgencyWalletConfigDto}; {@code creditAgency} came last (its field name had a capital C). */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"topUpLimit", "hasReachedLimitPercentage", "limitPercentage", "hasReachedCreditTerms",
            "remainingCreditTerms", "isBlocked", "paymentMethods", "latestTransactions", "creditAgency"})
    public record WalletConfig(Double topUpLimit, boolean hasReachedLimitPercentage, Double limitPercentage,
                               boolean hasReachedCreditTerms, Integer remainingCreditTerms, Boolean isBlocked,
                               List<PaymentMethod> paymentMethods, List<LatestTransaction> latestTransactions,
                               Integer creditAgency) {
    }

    @JsonPropertyOrder({"walletDetails", "agencyWalletConfig"})
    public record TopUpDetails(WalletDetails walletDetails, WalletConfig agencyWalletConfig) {
    }

    private record Fin(double topUp, double wallet, double creditBalance, double outstanding, double topUpReverse,
                       Double topUpLimit, double creditLimit, Integer creditTerms, LocalDate creditTermsDate,
                       Double reachPercentage, Integer warningPrompt, Integer creditAgency, boolean blocked,
                       double threshold) {
    }

    /** Null when the agency has no financial row (legacy answered an empty body). */
    public TopUpDetails details(PortalSessionUser user) {
        Fin fin = jdbc.sql("""
                        SELECT TOPUP_BALANCE, WALLET_AMOUNT, CREDIT_LIMIT_BALANCE, ODEYSYS_OS, TOPUP_REVERSE,
                               TOPUP_AMOUNT_LIMIT, CREDIT_LIMIT, CREDIT_TERMS, CREDIT_TERMS_DATE, REACHING_PERCENTAGE,
                               WARNING_PROMT, CREDIT_AGENCY, IS_BLOCKED, ODEYSYS_OS_THRESHOLD
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? LIMIT 1""")
                .param(user.getAgencyCode())
                .query((rs, i) -> {
                    Date termsDate = rs.getDate(9);
                    return new Fin(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4), rs.getDouble(5),
                            (Double) rs.getObject(6, Double.class), rs.getDouble(7),
                            (Integer) rs.getObject(8, Integer.class), termsDate == null ? null : termsDate.toLocalDate(),
                            (Double) rs.getObject(10, Double.class), (Integer) rs.getObject(11, Integer.class),
                            (Integer) rs.getObject(12, Integer.class), rs.getBoolean(13), rs.getDouble(14));
                })
                .optional().orElse(null);
        if (fin == null) {
            return null;
        }

        boolean blocked = fin.blocked();
        if (!blocked && fin.creditTermsDate() != null && fin.creditTermsDate().isBefore(LocalDate.now())
                && fin.outstanding() > fin.threshold()) {
            jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 1 WHERE ORGANIZATION_ID = ?")
                    .param(user.getAgencyCode()).update();
            blocked = true;
        }

        double wallet = fin.wallet();
        double topUp = fin.topUp();
        double creditBalance = fin.creditBalance();
        double agentPercent = user.getUserType() == 3 ? agentCreditPercent(user.getUserId()) : 0;
        if (agentPercent > 0) {
            // The agent may use only a share of the agency's balances (legacy getCreditWallet).
            wallet = wallet * agentPercent / 100;
            topUp = topUp * agentPercent / 100;
            creditBalance = creditBalance * agentPercent / 100;
        }
        boolean creditAgency = fin.creditAgency() != null && fin.creditAgency() != 0;
        double available = (creditAgency ? wallet : topUp) - fin.topUpReverse();

        double reach = fin.reachPercentage() == null ? 0 : fin.reachPercentage();
        boolean reachedLimit = reach > 0 && fin.creditLimit() - creditBalance > fin.creditLimit() * reach / 100;
        boolean reachedTerms = fin.warningPrompt() != null && fin.warningPrompt() > 0 && fin.outstanding() != 0
                && fin.creditTermsDate() != null && LocalDate.now().isAfter(
                fin.creditTermsDate().plusDays(fin.warningPrompt() - (fin.creditTerms() == null ? 0 : fin.creditTerms())));

        WalletDetails walletDetails = new WalletDetails(round2(available), round2(topUp),
                fin.creditTerms() == null ? 0 : fin.creditTerms(), round2(fin.outstanding()), round2(fin.creditLimit()),
                round2(pendingDeposits(user, agentPercent > 0)));
        WalletConfig config = new WalletConfig(fin.topUpLimit(), reachedLimit, fin.reachPercentage(), reachedTerms,
                fin.warningPrompt(), blocked, paymentMethods(user.getAgencyCode()), latestTransactions(user.getUserId()),
                fin.creditAgency());
        return new TopUpDetails(walletDetails, config);
    }

    /** Top-ups waiting for approval: the agent's own when the agent has a credit share, else the agency's. */
    private double pendingDeposits(PortalSessionUser user, boolean ownOnly) {
        Double sum = jdbc.sql("""
                        SELECT SUM(tp.AMOUNT) FROM TT_TS_AGENCY_TOPUP tp
                        JOIN ODEYSYS_AGENCY_ADVANCE_CREDIT oa ON tp.TP_REF_NO = oa.RECEIPT_NO
                        WHERE tp.APPROVAL_STATUS = 'P' AND""" + (ownOnly ? " tp.AGENT_ID = ?" : " tp.AGENCY_ID = ?"))
                .param(ownOnly ? String.valueOf(user.getUserId()) : user.getAgencyCode())
                .query(Double.class).optional().orElse(null);
        return sum == null ? 0 : sum;
    }

    /**
     * Payment methods for top-up (legacy {@code makePaymentTabs} + {@code filterForTopUp}): active modes of the
     * agency not limited to bookings; cash only without a gateway; "Credit Card" only with a gateway mapping.
     */
    private List<PaymentMethod> paymentMethods(String agencyCode) {
        record Mode(int id, String name, int throughGateway, Integer scope) {
        }
        List<Mode> modes = jdbc.sql("""
                        SELECT pm.PAYMENT_MODE_ID, pm.PAYMENT_MODE_NAME, pm.THROUGH_PG, po.USAGE_SCOPE
                        FROM TT_ORG_PAYMENT_OPTION po JOIN TT_TS_PAYMENT_MODE pm ON pm.PAYMENT_MODE_ID = po.PAYMENT_OPTION
                        WHERE po.ORGANIZATION_ID = ? AND pm.STATUS = 1 ORDER BY pm.PAYMENT_MODE_ID""")
                .param(agencyCode)
                .query((rs, i) -> new Mode(rs.getInt(1), rs.getString(2), rs.getInt(3), (Integer) rs.getObject(4, Integer.class)))
                .list();
        List<PaymentMethod> methods = new ArrayList<>();
        for (Mode mode : modes) {
            boolean bookingOnly = modes.stream().anyMatch(m -> m.id() == mode.id() && Integer.valueOf(1).equals(m.scope()));
            boolean alreadyAdded = methods.stream().anyMatch(m -> m.id() == mode.id());
            if (bookingOnly || alreadyAdded || mode.name() == null || mode.name().isBlank()) {
                continue;
            }
            boolean include;
            if (mode.throughGateway() == 0) {
                include = "cash".equalsIgnoreCase(mode.name());
            } else if ("Credit Card".equalsIgnoreCase(mode.name())) {
                Integer mapped = jdbc.sql("""
                                SELECT COUNT(*) FROM TT_ORG_PAYMENT_METHOD_PG WHERE ORGANIZATION_ID = ? AND PAYMENT_OPTION = ?""")
                        .params(agencyCode, mode.id()).query(Integer.class).single();
                include = mapped != null && mapped > 0;
            } else {
                include = true;
            }
            if (include) {
                methods.add(new PaymentMethod(mode.id(), SURCHARGED_GATEWAYS.contains(mode.id()) ? surcharge : 0));
            }
        }
        return methods;
    }

    /** The user's last five top-ups, with legacy mode/status codes. */
    private List<LatestTransaction> latestTransactions(int userId) {
        return jdbc.sql("""
                        SELECT TA.TP_REF_NO, OA.AMOUNT, DATE_FORMAT(TA.CREATION_TIME, '%d-%m-%Y'), OA.PAYMENT_MODE,
                               OA.VERIFIED, OA.ODEYSYS_STATUS
                        FROM TT_TS_AGENCY_TOPUP TA JOIN ODEYSYS_AGENCY_ADVANCE_CREDIT OA ON TA.TP_REF_NO = OA.RECEIPT_NO
                        WHERE TA.AGENT_ID = ? ORDER BY TA.ID DESC LIMIT 5""")
                .param(String.valueOf(userId))
                .query((rs, i) -> new LatestTransaction(rs.getString(1), rs.getBigDecimal(2), rs.getString(3),
                        mode(rs.getString(4)), status(rs.getString(5), rs.getInt(6))))
                .list();
    }

    private static int mode(String paymentMode) {
        if ("C".equals(paymentMode)) {
            return 0;
        }
        return "A".equals(paymentMode) ? 1 : -1;
    }

    /** Legacy {@code TransactionStatus}: verified flag + finance status. */
    private static int status(String verified, int financeStatus) {
        if ("P".equals(verified)) {
            return switch (financeStatus) {
                case 0 -> 0;
                case 1 -> 1;
                case 2 -> 2;
                case 6 -> 6;
                default -> -1;
            };
        }
        if ("Y".equals(verified) && financeStatus == 1) {
            return 3;
        }
        if ("N".equals(verified) && financeStatus == 1) {
            return 4;
        }
        return -1;
    }

    private double agentCreditPercent(int userId) {
        return jdbc.sql("SELECT CREDIT_LIMIT FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?").param(userId)
                .query(String.class).list().stream().findFirst()
                .filter(v -> v != null && !v.isBlank())
                .map(v -> {
                    try {
                        return Double.parseDouble(v.trim());
                    } catch (NumberFormatException e) {
                        return 0d;
                    }
                }).orElse(0d);
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
