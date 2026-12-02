package com.odeysys.portal.financial;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.session.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Agency wallet details and payment methods. Port of legacy {@code FinancialServiceImpl} and
 * {@code OrganizationServiceV2Impl.fetchFinancialDetailForOrganization}: same figures, warnings and payment-method
 * rules. Like legacy, an agency whose credit terms ran out with outstanding above its threshold is blocked here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinancialService {

    static final String CREDIT_USED = "You have used more than %s%% of your available credit limit. Please make payment"
            + " on time to continue uninterrupted use of your wallet.";
    static final String DAYS_REMAINING = "You have %d days remaining to clear your outstanding against the credit"
            + " limit. Please make payment on time to continue uninterrupted use of your wallet.";
    static final String WALLET_BLOCKED = "You have exceeded the terms of your credit limit, due to which your wallet is"
            + " blocked. Please clear the outstanding to continue booking with your wallet. In the meantime, you may"
            + " use credit card to make the booking.";
    static final String PAYMENT_OPTIONS_FAILED = "Failed to getting available payment options";

    /** Payment methods by name (legacy {@code PaymentMethodEnum}); CREDIT AGRICOLE is matched by id 16. */
    private static final Set<String> BOOKING_METHODS = Set.of("Wallet", "BANQUE MISR", "CREDIT AGRICOLE", "Mobile Payment");
    private static final Set<String> TOP_UP_METHODS = Set.of("Cash", "Credit Card", "Fawry");
    private static final int CREDIT_AGRICOLE_ID = 16;

    private final JdbcClient jdbc;

    /** Legacy message key {@code payment.surcharge}: the card surcharge shown for gateway payment methods. */
    @Value("${odeysys.portal.payment.surcharge:0}")
    private double gatewaySurcharge;

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"walletBalance", "topUpBalance", "creditLimit", "walletBlocked", "reachCreditLimit",
            "reachDayOutStandingLimit", "warningMessages", "currencyCode"})
    public record FinancialDetails(Double walletBalance, Double topUpBalance, Double creditLimit, boolean walletBlocked,
                                   boolean reachCreditLimit, boolean reachDayOutStandingLimit,
                                   List<String> warningMessages, String currencyCode) {

        static FinancialDetails empty() {
            return new FinancialDetails(null, null, null, false, false, false, null, null);
        }
    }

    @JsonPropertyOrder({"id", "paymentMethod", "surCharge"})
    public record PaymentMethod(Integer id, String paymentMethod, double surCharge) {
    }

    private record Row(BigDecimal wallet, BigDecimal creditBalance, BigDecimal creditLimit, BigDecimal topUp,
                       BigDecimal reachPercentage, BigDecimal outstanding, BigDecimal topUpReverse, Integer creditTerms,
                       Integer warningPrompt, boolean blocked, LocalDate creditTermsDate, BigDecimal threshold,
                       Integer creditAgency) {
    }

    /** {@code GET /v2/financial/financial-details}. */
    public FinancialDetails financialDetails(PortalSessionUser user) {
        String organization = user.getAgencyCode() != null ? user.getAgencyCode() : user.getBranchCode();
        try {
            Row row = jdbc.sql("""
                            SELECT WALLET_AMOUNT, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT, TOPUP_BALANCE, REACHING_PERCENTAGE,
                                   ODEYSYS_OS, TOPUP_REVERSE, CREDIT_TERMS, WARNING_PROMT, IS_BLOCKED, CREDIT_TERMS_DATE,
                                   ODEYSYS_OS_THRESHOLD, CREDIT_AGENCY
                            FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ?""")
                    .param(organization)
                    .query((rs, i) -> {
                        Date termsDate = rs.getDate(11);
                        return new Row(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
                                rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                                (Integer) rs.getObject(8, Integer.class), (Integer) rs.getObject(9, Integer.class),
                                rs.getBoolean(10), termsDate == null ? null : termsDate.toLocalDate(), rs.getBigDecimal(12),
                                (Integer) rs.getObject(13, Integer.class));
                    })
                    .list().stream().findFirst().orElse(null);
            if (row == null) {
                return FinancialDetails.empty();
            }

            boolean blocked = row.blocked();
            if (!blocked && row.creditTermsDate() != null && row.outstanding() != null
                    && row.creditTermsDate().isBefore(LocalDate.now())
                    && row.outstanding().doubleValue() > (row.threshold() == null ? 0 : row.threshold().doubleValue())) {
                // Credit terms passed with outstanding above the threshold: the wallet is blocked (legacy rule).
                jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 1 WHERE ORGANIZATION_ID = ?").param(organization).update();
                blocked = true;
            }

            Double wallet = number(row.wallet());
            Double creditBalance = number(row.creditBalance());
            Double creditLimit = number(row.creditLimit());
            Double topUp = number(row.topUp());
            if (user.getUserType() == 3) {
                if (row.creditAgency() != null && row.creditAgency() == 1) {
                    double percent = agentCreditPercent(user.getUserId());
                    if (percent > 0) {
                        wallet = wallet * percent / 100;
                        creditBalance = creditBalance * percent / 100;
                        topUp = topUp * percent / 100;
                    }
                } else {
                    creditLimit = null;
                    creditBalance = null;
                    wallet = topUp;
                }
            }

            List<String> warnings = new ArrayList<>();
            boolean reachCredit = false;
            double reach = row.reachPercentage() == null ? 0 : row.reachPercentage().doubleValue();
            if (reach > 0 && creditLimit != null && creditBalance != null) {
                double reachAmount = creditLimit * reach / 100;
                if (creditLimit - creditBalance > reachAmount) {
                    warnings.add(String.format(CREDIT_USED, reach));
                }
                double rounded = BigDecimal.valueOf(creditLimit * reach / 100).setScale(3, RoundingMode.HALF_EVEN).doubleValue();
                reachCredit = creditLimit - creditBalance > rounded;
            }
            boolean reachDays = false;
            if (row.warningPrompt() != null && row.warningPrompt() > 0 && row.outstanding() != null
                    && row.outstanding().doubleValue() != 0 && row.creditTermsDate() != null) {
                int terms = row.creditTerms() == null ? 0 : row.creditTerms();
                reachDays = LocalDate.now().isAfter(row.creditTermsDate().plusDays(row.warningPrompt() - terms));
                if (reachDays) {
                    warnings.add(String.format(DAYS_REMAINING, terms - row.warningPrompt()));
                }
            }
            double topUpReverse = row.topUpReverse() == null ? 0 : row.topUpReverse().doubleValue();
            if (blocked && topUp != null && topUp - topUpReverse <= 0) {
                warnings.add(WALLET_BLOCKED);
            }
            return new FinancialDetails(wallet, topUp, creditBalance, blocked, reachCredit, reachDays, warnings,
                    user.getAgencyCurrency());
        } catch (RuntimeException e) {
            // Legacy answered an empty object on any failure.
            log.error("[FinancialService][financialDetails] organization {}", organization, e);
            return FinancialDetails.empty();
        }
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

    /** {@code GET /v2/financial/available-payment-methods}: the agency's enabled methods for booking or top-up. */
    public List<PaymentMethod> paymentMethods(PortalSessionUser user, boolean isTopUp) {
        String organization = user.getAgencyCode() != null ? user.getAgencyCode() : user.getBranchCode();
        record Mode(int id, String name, int throughGateway, Integer usageScope) {
        }
        List<Mode> modes;
        try {
            modes = jdbc.sql("""
                            SELECT ttpm.PAYMENT_MODE_ID, ttpm.PAYMENT_MODE_NAME, ttpm.THROUGH_PG, topo.USAGE_SCOPE
                            FROM TT_TS_PAYMENT_MODE ttpm
                            JOIN TT_ORG_PAYMENT_OPTION topo ON topo.PAYMENT_OPTION = ttpm.PAYMENT_MODE_ID
                            WHERE topo.ORGANIZATION_ID = ? AND ttpm.STATUS = 1""")
                    .param(organization)
                    .query((rs, i) -> new Mode(rs.getInt(1), rs.getString(2), rs.getInt(3),
                            (Integer) rs.getObject(4, Integer.class)))
                    .list();
        } catch (RuntimeException e) {
            log.error("[FinancialService][paymentMethods] organization {}", organization, e);
            throw new LegacyErrorModelException(404, PAYMENT_OPTIONS_FAILED);
        }
        Set<String> allowedNames = isTopUp ? TOP_UP_METHODS : BOOKING_METHODS;
        return modes.stream()
                .filter(mode -> allowedNames.contains(mode.name()) || (!isTopUp && mode.id() == CREDIT_AGRICOLE_ID))
                // Gateway methods without a gateway cannot be used.
                .filter(mode -> !((mode.id() == 14 || mode.id() == CREDIT_AGRICOLE_ID) && mode.throughGateway() == 0))
                // Agency setting: 1 booking, 2 top-up, 3 or empty both.
                .filter(mode -> mode.usageScope() == null || mode.usageScope() == 3
                        || mode.usageScope() == (isTopUp ? 2 : 1))
                .sorted(Comparator.comparingInt(Mode::id))
                .map(mode -> new PaymentMethod(mode.id(), mode.name(), mode.throughGateway() == 1 ? gatewaySurcharge : 0.0))
                .toList();
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }
}
