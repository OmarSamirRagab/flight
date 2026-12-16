package com.odeysys.portal.topup.service;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.financial.model.PaymentMode;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.topup.dto.LatestTransaction;
import com.odeysys.portal.topup.dto.PaymentMethod;
import com.odeysys.portal.topup.dto.PaymentType;
import com.odeysys.portal.topup.dto.TopUpDetails;
import com.odeysys.portal.topup.dto.WalletConfig;
import com.odeysys.portal.topup.dto.WalletDetails;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository;
import com.odeysys.portal.topup.repository.TopUpBalanceRepository.FinRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /v2/topUp}: wallet figures, limits, the agency's top-up payment methods and the user's last five
 * top-ups. Port of legacy {@code TopUpAppServiceImpl.getTopUpDetails} / {@code TopupService}. Like legacy, an agency
 * whose credit terms have passed with outstanding above its threshold is blocked here.
 */
@Service
@RequiredArgsConstructor
public class TopUpBalanceService {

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
    private final PaymentModePolicy paymentModes;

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
        Double agentPercent = user.getUserType() == 3 ? agentCreditPercent(user.getUserId()) : null;
        boolean limitedAgent = agentPercent != null && agentPercent >= 0;
        if (limitedAgent) {
            // The agent may use only a share of the agency's balances (legacy getCreditWallet); 0% leaves nothing.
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
                round2(pendingDeposits(user, limitedAgent)));
        WalletConfig config = new WalletConfig(fin.topUpLimit(), reachedLimit, fin.reachPercentage(), reachedTerms,
                fin.warningPrompt(), blocked, paymentMethods(user), latestTransactions(user.getUserId()),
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
     * Payment methods for top-up (legacy {@code makePaymentTabs} + {@code filterForTopUp}): active modes allowed for
     * top-up that support the agency's currency. "Credit Card" needs a gateway mapping; the wallet cannot top itself
     * up. The charge is the same % a bank top-up is started with.
     */
    private List<PaymentMethod> paymentMethods(PortalSessionUser user) {
        List<PaymentMode> modes = paymentModes.modes(user);
        Map<Integer, Double> percents = paymentModes.chargePercents(user, modes);
        List<PaymentMethod> methods = new ArrayList<>();
        for (PaymentMode mode : modes) {
            boolean refused = modes.stream().anyMatch(m -> m.id() == mode.id() && !m.allowedFor(true));
            boolean alreadyAdded = methods.stream().anyMatch(m -> m.id() == mode.id());
            if (refused || alreadyAdded || mode.name() == null || mode.name().isBlank()
                    || "Wallet".equalsIgnoreCase(mode.name()) || !mode.supports(user.getAgencyCurrency())) {
                continue;
            }
            if ("Credit Card".equalsIgnoreCase(mode.name())) {
                Integer mapped = mode.throughGateway()
                        ? repository.countGatewayMappings(user.getAgencyCode(), mode.id()) : null;
                if (mapped == null || mapped == 0) {
                    continue;
                }
            }
            methods.add(new PaymentMethod(mode.id(), percents.getOrDefault(mode.id(), 0.0)));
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

    /** Null when blank, i.e. no limit. */
    private Double agentCreditPercent(int userId) {
        return repository.findAgentCreditLimit(userId)
                .filter(v -> v != null && !v.isBlank())
                .map(v -> {
                    try {
                        return Double.parseDouble(v.trim());
                    } catch (NumberFormatException e) {
                        return null;
                    }
                }).orElse(null);
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
