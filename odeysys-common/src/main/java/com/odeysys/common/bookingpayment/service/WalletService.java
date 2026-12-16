package com.odeysys.common.bookingpayment.service;

import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.model.TransactionStatus;
import com.odeysys.common.bookingpayment.repository.BookingTransactionRepository;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Change;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Wallet;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The agency wallet of a booking payment: port of legacy {@code ProcessMakePaymentHelper.isBookingAllow},
 * {@code validateAndUpdateWalletBalance}, {@code updateWalletBalance} and {@code saveWalletTransactionAudit}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WalletService {

    private static final int PORTAL = 1;
    private static final int AGENT_USER_TYPE = 3;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final DateTimeFormatter MOD_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WalletRepository wallets;
    private final BookingTransactionRepository transactions;

    /** The debit did not happen; nothing was written. */
    public static class DebitRefusedException extends RuntimeException {
        public DebitRefusedException(String message) {
            super(message);
        }
    }

    /**
     * Whether the wallet can pay {@code amount} now. Like legacy, a wallet whose credit terms ran out with outstanding
     * above its threshold is blocked here.
     */
    @Transactional
    public boolean canPay(Payer payer, BigDecimal amount) {
        Wallet wallet = wallets.find(payer.organization()).orElse(null);
        if (wallet == null) {
            log.warn("[WalletService][canPay] {} has no wallet", payer.organization());
            return false;
        }
        boolean blocked = wallet.blocked();
        if (!blocked && mustBeBlocked(wallet)) {
            wallets.block(payer.organization());
            blocked = true;
        }
        boolean creditAllowed = payer.bookingFrom() != PORTAL || wallet.topUp().compareTo(amount) >= 0
                || wallet.creditAgency();
        return !blocked && creditAllowed && covers(payer, wallet, amount);
    }

    /**
     * Takes the payment from the wallet, marks the transaction paid and writes the audit entry, all or nothing. The
     * transaction moves from initiated to paid in the same commit, so one payment is never taken twice.
     *
     * @throws DebitRefusedException the balance no longer covers it or the payment was already handled
     */
    @Transactional
    public void debit(Payer payer, StartedPayment payment) {
        PaymentAmounts amounts = payment.amounts();
        BigDecimal amount = amounts.walletAmount();
        Wallet wallet = wallets.lock(payer.organization())
                .orElseThrow(() -> new DebitRefusedException("No wallet for " + payer.organization()));
        boolean fromTopUp = wallet.topUp().compareTo(amount) >= 0;
        // Blocked meanwhile: the top-up balance may still pay. Legacy then "paid" a credit booking without any debit.
        if (!covers(payer, wallet, amount) || !fromTopUp && wallet.blocked()) {
            throw new DebitRefusedException("Insufficient balance (" + wallet.available() + ") in your wallet.");
        }
        if (!transactions.moveStatus(payment.transactionPk(), TransactionStatus.INITIATED, TransactionStatus.PAID)) {
            throw new DebitRefusedException("Payment " + payment.transactionId() + " was already handled");
        }
        LocalDateTime now = LocalDateTime.now();
        Change change = fromTopUp ? topUpChange(wallet, amounts) : creditChange(wallet, amounts);
        if (wallets.apply(payer.organization(), change, payer.userId(), payment.transactionId(),
                MOD_TIME.format(now)) != 1) {
            throw new IllegalStateException("Wallet of " + payer.organization() + " was not updated");
        }
        transactions.updateWalletMode(payment.transactionPk(), fromTopUp ? 0 : 1);
        audit(payer, payment, now);
        log.info("[WalletService][debit] {} transaction={} wallet {} {}", payer.organization(),
                payment.transactionId(), change.wallet(), payer.currency());
    }

    /**
     * The audit entry of a payment (the balances as they are now), the next sequence taken under a lock. Written once,
     * after the payment succeeded; legacy also wrote one before charging, with {@code ENTRY_COUNT} 0, which its report
     * left out.
     */
    @Transactional
    public void audit(Payer payer, StartedPayment payment, LocalDateTime now) {
        Wallet balances = wallets.find(payer.organization()).orElse(null);
        if (balances == null) {
            log.warn("[WalletService][audit] {} has no wallet, transaction {} not audited", payer.organization(),
                    payment.transactionId());
            return;
        }
        BigDecimal total = payment.amounts().total();
        BigDecimal audited = payer.roundUpStatus() == 0 ? total.setScale(0, RoundingMode.CEILING)
                : total.setScale(Math.max(2, payer.decimals()), RoundingMode.HALF_EVEN);
        wallets.insertBookingAudit(payer.organization(), wallets.lockLastAuditSequence(payer.organization()) + 1,
                payment.mode().id(), audited, payer.currency(), balances, payment.transactionId(), payer.userType(),
                payer.userId(), Timestamp.valueOf(now));
    }

    /**
     * Legacy quirk kept so the balances match: paid from the top-up balance, the round-up adjustment is taken OFF the
     * debit ({@code payAmount - adjustment}) although the recorded total and the audit add it. The credit path adds it.
     */
    static Change topUpChange(Wallet wallet, PaymentAmounts amounts) {
        BigDecimal debit = amounts.payAmount().subtract(amounts.adjustment()).negate();
        return new Change(debit, debit, BigDecimal.ZERO, BigDecimal.ZERO, newTermsDate(wallet));
    }

    /**
     * On credit: the outstanding grows and the credit balance shrinks by the amount. When the wallet would fall below
     * the credit limit and some top-up balance is left, that is used first and only the rest goes on credit.
     */
    static Change creditChange(Wallet wallet, PaymentAmounts amounts) {
        BigDecimal amount = amounts.walletAmount();
        BigDecimal outstanding = amount;
        BigDecimal topUp = BigDecimal.ZERO;
        BigDecimal walletAfter = wallet.topUp().add(wallet.creditBalance()).subtract(amounts.payAmount())
                .add(amounts.adjustment());
        if (walletAfter.compareTo(wallet.creditLimit()) < 0 && wallet.topUp().signum() > 0) {
            topUp = wallet.topUp().negate();
            outstanding = amount.subtract(wallet.topUp());
        }
        return new Change(amount.negate(), topUp, outstanding.negate(), outstanding, newTermsDate(wallet));
    }

    /** Legacy restarted the credit terms with every booking made while the outstanding was within the threshold. */
    private static LocalDateTime newTermsDate(Wallet wallet) {
        return wallet.creditTerms() != null
                && wallet.outstanding().compareTo(BigDecimal.valueOf(wallet.outstandingThreshold())) <= 0
                ? LocalDate.now().plusDays(wallet.creditTerms()).atStartOfDay() : null;
    }

    private boolean covers(Payer payer, Wallet wallet, BigDecimal amount) {
        if (wallet.available().compareTo(amount) < 0) {
            return false;
        }
        BigDecimal share = agentShare(payer);
        // Legacy isWithinPermittedWallet: the agent's % of the whole wallet, the reversed top-ups included.
        return share == null || amount.compareTo(wallet.wallet().multiply(share).divide(HUNDRED)) <= 0;
    }

    /** The agent's share in %, null for no limit (other user types, blank or negative value). */
    private BigDecimal agentShare(Payer payer) {
        if (payer.userType() != AGENT_USER_TYPE) {
            return null;
        }
        String text = wallets.findAgentShare(payer.userId()).orElse("").trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            BigDecimal share = new BigDecimal(text);
            return share.signum() < 0 ? null : share;
        } catch (NumberFormatException e) {
            log.warn("[WalletService][agentShare] user {} has an unreadable wallet share, nothing allowed",
                    payer.userId());
            return BigDecimal.ZERO;
        }
    }

    private static boolean mustBeBlocked(Wallet wallet) {
        return wallet.creditTermsDate() != null && wallet.creditTermsDate().isBefore(LocalDateTime.now())
                && wallet.outstanding().compareTo(BigDecimal.valueOf(wallet.outstandingThreshold())) > 0;
    }
}
