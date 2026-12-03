package com.odeysys.portal.topup.service;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.topup.dto.LatestTransaction;
import com.odeysys.portal.topup.dto.PaymentMethod;
import com.odeysys.portal.topup.dto.PaymentType;
import com.odeysys.portal.topup.dto.TopUpDetails;
import com.odeysys.portal.topup.dto.WalletConfig;
import com.odeysys.portal.topup.dto.WalletDetails;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository.FinRow;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository.PaymentModeRow;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    /** How a cash top-up was paid (legacy {@code com.tt.nc.enums.PaymentType} without OnFlyMarkup_Refund). */
    static final List<PaymentType> PAYMENT_TYPES = List.of(
            new PaymentType(0, "bankTransfer"),
            new PaymentType(1, "bankDeposit"),
            new PaymentType(2, "cashDeposit"),
            new PaymentType(3, "Discount"),
            new PaymentType(4, "Refund"),
            new PaymentType(5, "Compensation"),
            new PaymentType(6, "qRCodeDeposit"));

    private final TopUpBalanceRepository repository;

    /** Legacy message key {@code payment.surcharge}: card surcharge percentage. */
    @Value("${odeysys.portal.payment.surcharge:0}")
    private double surcharge;

    /** {@code GET /v2/topUp/payment-methods}: how a cash top-up can be paid. */
    public List<PaymentType> paymentTypes() {
        return PAYMENT_TYPES;
    }

    /** Null when the agency has no financial row (legacy answered an empty body). */
    public TopUpDetails details(PortalSessionUser user) {
        FinRow fin = repository.findFinancialRow(user.getAgencyCode()).orElse(null);
        if (fin == null) {
            return null;
        }

        boolean blocked = fin.blocked();
        if (!blocked && fin.creditTermsDate() != null && fin.creditTermsDate().isBefore(LocalDate.now())
                && fin.outstanding() > fin.threshold()) {
            repository.blockWallet(user.getAgencyCode());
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
        Double sum = repository.sumPendingDeposits(ownOnly,
                ownOnly ? String.valueOf(user.getUserId()) : user.getAgencyCode());
        return sum == null ? 0 : sum;
    }

    /**
     * Payment methods for top-up (legacy {@code makePaymentTabs} + {@code filterForTopUp}): active modes of the
     * agency not limited to bookings; cash only without a gateway; "Credit Card" only with a gateway mapping.
     */
    private List<PaymentMethod> paymentMethods(String agencyCode) {
        List<PaymentModeRow> modes = repository.findPaymentModes(agencyCode);
        List<PaymentMethod> methods = new ArrayList<>();
        for (PaymentModeRow mode : modes) {
            boolean bookingOnly = modes.stream().anyMatch(m -> m.id() == mode.id() && Integer.valueOf(1).equals(m.scope()));
            boolean alreadyAdded = methods.stream().anyMatch(m -> m.id() == mode.id());
            if (bookingOnly || alreadyAdded || mode.name() == null || mode.name().isBlank()) {
                continue;
            }
            boolean include;
            if (mode.throughGateway() == 0) {
                include = "cash".equalsIgnoreCase(mode.name());
            } else if ("Credit Card".equalsIgnoreCase(mode.name())) {
                Integer mapped = repository.countGatewayMappings(agencyCode, mode.id());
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
        return repository.findLatestTopUps(String.valueOf(userId)).stream()
                .map(row -> new LatestTransaction(row.id(), row.amount(), row.date(), mode(row.paymentMode()),
                        status(row.verified(), row.financeStatus())))
                .toList();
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
        return repository.findAgentCreditLimit(userId)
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
