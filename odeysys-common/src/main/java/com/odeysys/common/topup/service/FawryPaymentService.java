package com.odeysys.common.topup.service;

import com.odeysys.common.topup.client.FawryClient;
import com.odeysys.common.topup.model.FawryPayment;
import com.odeysys.common.topup.model.StoredTopUp;
import com.odeysys.common.topup.model.TopUp;
import com.odeysys.common.topup.repository.FawryPaymentRepository;
import com.odeysys.common.topup.repository.TopUpLedgerRepository;
import com.odeysys.common.topup.repository.TopUpLedgerRepository.Balances;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Records what Fawry says of a payment: the portal after Fawry's callback, the admin when someone checks a top-up. Money
 * is believed only from Fawry's own status, for the stored amount, and recorded once, whoever comes first.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FawryPaymentService {

    public enum Settlement {
        /** Recorded now; the top-up waits for approval. */
        SETTLED,
        ALREADY_SETTLED,
        NOT_PAID,
        /** Paid, but not the amount of the top-up. Nothing is recorded. */
        WRONG_AMOUNT,
        /** Paid, but the stored transaction is missing or not waiting for a payment. Nothing is recorded. */
        NOT_POSSIBLE
    }

    private static final String PAID = "PAID";
    private static final int PAYMENT_INITIATED = 4;
    private static final int PAYMENT_SUCCESS = 5;
    private static final int SUCCESS = 2;
    private static final int FAWRY_PAYMENT_MODE = 0;
    private static final int AGENT = 3;

    private final FawryPaymentRepository payments;
    private final TopUpLedgerRepository ledger;
    private final TransactionTemplate transaction;

    public Optional<FawryPayment> findByMerchantReference(String merchantReference) {
        return payments.findByMerchantReference(merchantReference);
    }

    public Optional<FawryPayment> findByTopUp(String tpRefNo) {
        return payments.findByTopUp(tpRefNo);
    }

    public Settlement settle(FawryPayment payment, FawryClient.Status status) {
        if (!status.known() || !PAID.equalsIgnoreCase(status.orderStatus())) {
            return Settlement.NOT_PAID;
        }
        if (PAID.equals(payment.status())) {
            return Settlement.ALREADY_SETTLED;
        }
        if (status.paymentAmount() == null || status.paymentAmount().compareTo(money(payment.amount())) != 0) {
            log.warn("[FawryPaymentService][settle] top-up {} is {} but Fawry reports {} paid", payment.tpRefNo(),
                    payment.amount(), status.paymentAmount());
            return Settlement.WRONG_AMOUNT;
        }
        if (Boolean.TRUE.equals(transaction.execute(tx -> record(payment)))) {
            log.info("[FawryPaymentService][settle] top-up {} paid", payment.tpRefNo());
            return Settlement.SETTLED;
        }
        // Read again, after the transaction: somebody else may just have recorded it.
        boolean done = find(payment).map(stored -> stored.paymentStatus() == PAYMENT_SUCCESS).orElse(false);
        if (!done) {
            log.error("[FawryPaymentService][settle] top-up {} is paid at Fawry but cannot be recorded", payment.tpRefNo());
        }
        return done ? Settlement.ALREADY_SETTLED : Settlement.NOT_POSSIBLE;
    }

    /** The customer did not pay in time. False when the top-up no longer waited for the payment. */
    public boolean expire(FawryPayment payment) {
        return payments.expireAdvanceCredit(payment.tpRefNo());
    }

    private Optional<StoredTopUp> find(FawryPayment payment) {
        return ledger.findByTransactionId(payment.organization(), payment.transactionId());
    }

    private boolean record(FawryPayment payment) {
        TopUp topUp = find(payment).map(StoredTopUp::topUp).orElse(null);
        if (topUp == null || ledger.updatePaymentStatusIfCurrent(topUp.transactionPk(), PAYMENT_INITIATED, PAYMENT_SUCCESS) != 1) {
            return false;
        }
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int userId = payment.userId();
        ledger.updateTopUpStatus(String.valueOf(SUCCESS), topUp.transactionId(), now, userId, topUp.topUpId());
        ledger.updateTopUpInvoice(topUp.amount(), topUp.transactionId(), SUCCESS, now, userId, topUp.topUpId());
        ledger.updateOrderStatus(SUCCESS, now, topUp.orderPk());
        ledger.updateOrderProductRef(topUp.tpRefNo(), topUp.transactionId(), now, userId, topUp.orderPk());
        ledger.updateTransactionDetailsStatus(SUCCESS, now, topUp.transactionPk());

        int sequence = ledger.lockLastWalletAuditSeq(payment.organization()) + 1;
        Balances balances = ledger.findBalances(payment.organization()).orElse(new Balances(0, 0, 0, 0));
        ledger.insertWalletAudit(payment.organization(), sequence, FAWRY_PAYMENT_MODE, now, money(topUp.total()).doubleValue(),
                topUp.currency(), balances.creditLimit(), balances.wallet() + topUp.amount(), balances.topUp() + topUp.amount(),
                balances.creditBalance(), topUp.transactionId(), AGENT, userId);

        payments.releaseAdvanceCredit(payment.tpRefNo());
        payments.markPaid(payment.id(), now);
        return true;
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
