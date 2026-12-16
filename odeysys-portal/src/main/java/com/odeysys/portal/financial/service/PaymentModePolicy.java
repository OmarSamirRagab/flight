package com.odeysys.portal.financial.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.financial.enums.PaymentErrorCode;
import com.odeysys.portal.financial.model.PaymentMode;
import com.odeysys.portal.financial.repository.PaymentModeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which payment modes the user's organization may use and the bank charge each one takes; every payment goes through
 * here. Port of the rules of legacy {@code FinancialServiceImpl}, {@code BankCharge} and {@code PaymentCurrency}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentModePolicy {

    public static final int BANQUE_MISR = 14;
    public static final int CREDIT_AGRICOLE = 16;

    static final String NOT_FOR_BOOKING = "This payment method is not enabled for bookings.";
    static final String NOT_FOR_TOP_UP = "This payment method is not enabled for top-up.";
    static final String NOT_AVAILABLE = "This payment method is not available for your agency.";
    static final String NOT_FOR_CURRENCY = "This payment method does not support your agency's currency (%s).";
    static final String CHARGE_CHANGED =
            "The bank charge has changed to %s%%. Nothing was charged: review the new amount and pay again.";
    /** Below a hundredth of a percent the shown and current % are the same (rounding in the browser). */
    private static final double PERCENT_TOLERANCE = 0.005;

    /** The only modes that take a bank charge; every other mode is charged 0. */
    private static final Set<Integer> BANKS = Set.of(BANQUE_MISR, CREDIT_AGRICOLE);

    private final PaymentModeRepository repository;

    /** Legacy message key {@code payment.surcharge}: bank charge % when neither agency, branch nor bank sets one. */
    @Value("${odeysys.portal.payment.surcharge:2}")
    private double defaultPercent;

    public static boolean isBank(int paymentMode) {
        return BANKS.contains(paymentMode);
    }

    /** The active payment modes of the user's own organization: the agency, or the branch for a branch user. */
    public List<PaymentMode> modes(PortalSessionUser user) {
        return repository.findActive(organization(user));
    }

    /**
     * Refuses a mode the organization or the Payment Methods screen switched off for this use, or that does not
     * support the agency's currency. A mode without a setting is let through, as legacy.
     */
    public void requireAllowed(PortalSessionUser user, int paymentMode, boolean topUp) {
        List<PaymentMode> modes = modes(user);
        if (modes.stream().anyMatch(mode -> mode.id() == paymentMode && !mode.allowedFor(topUp))) {
            throw LegacyApiException.badRequest(topUp ? NOT_FOR_TOP_UP : NOT_FOR_BOOKING);
        }
        String currency = user.getAgencyCurrency();
        if (modes.stream().anyMatch(mode -> mode.id() == paymentMode && !mode.supports(currency))) {
            log.debug("[PaymentModePolicy][requireAllowed] mode {} does not support {} of {}", paymentMode, currency,
                    organization(user));
            throw new BadRequestException(String.format(NOT_FOR_CURRENCY, currency));
        }
    }

    /**
     * Bank charge % by payment mode id: the agency's own, else its branch's, else the bank's default, else the
     * configured default.
     */
    public Map<Integer, Double> chargePercents(PortalSessionUser user, List<PaymentMode> modes) {
        Map<Integer, BigDecimal> branch = modes.stream().anyMatch(mode -> isBank(mode.id())) ? branchPercents(user)
                : Map.of();
        Map<Integer, Double> percents = new HashMap<>();
        for (PaymentMode mode : modes) {
            percents.put(mode.id(), isBank(mode.id())
                    ? percent(mode.organizationPercent(), branch.get(mode.id()), mode.bankPercent()) : 0.0);
        }
        return percents;
    }

    /**
     * The % to charge now for a payment.
     *
     * @param displayedPercent the % the page showed, or null; a different current % refuses the payment with
     *                         {@link PaymentErrorCode#BANK_CHARGE_CHANGED}, so nobody pays an amount they did not see
     */
    public double chargePercent(PortalSessionUser user, int paymentMode, Double displayedPercent) {
        Double percent = chargePercents(user, modes(user)).get(paymentMode);
        if (percent == null) {
            // Not an option of this organization: the page never offers it, so refuse rather than guess a charge.
            throw new BadRequestException(NOT_AVAILABLE);
        }
        if (isBank(paymentMode) && displayedPercent != null
                && !(Math.abs(displayedPercent - percent) <= PERCENT_TOLERANCE)) {
            log.debug("[PaymentModePolicy][chargePercent] mode {} of {}: page showed {}%, current {}%", paymentMode,
                    organization(user), displayedPercent, percent);
            throw new ConflictException(PaymentErrorCode.BANK_CHARGE_CHANGED, String.format(CHARGE_CHANGED,
                    BigDecimal.valueOf(percent).stripTrailingZeros().toPlainString()));
        }
        return percent;
    }

    private Map<Integer, BigDecimal> branchPercents(PortalSessionUser user) {
        String agency = user.getAgencyCode();
        String branch = user.getBranchCode();
        if (agency == null || branch == null || branch.equals(agency)) {
            return Map.of();
        }
        Map<Integer, BigDecimal> percents = new HashMap<>();
        for (PaymentMode mode : repository.findActive(branch)) {
            if (mode.organizationPercent() != null) {
                percents.put(mode.id(), mode.organizationPercent());
            }
        }
        return percents;
    }

    private double percent(BigDecimal agency, BigDecimal branch, BigDecimal bank) {
        BigDecimal first = agency != null ? agency : branch != null ? branch : bank;
        return first == null ? defaultPercent : first.doubleValue();
    }

    private static String organization(PortalSessionUser user) {
        return user.getAgencyCode() != null ? user.getAgencyCode() : user.getBranchCode();
    }
}
