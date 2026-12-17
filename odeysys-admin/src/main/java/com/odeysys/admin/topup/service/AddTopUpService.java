package com.odeysys.admin.topup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.admin.topup.dto.AddTopUpRequest;
import com.odeysys.admin.topup.dto.TopUpMessage;
import com.odeysys.admin.topup.model.TopUpPaymentType;
import com.odeysys.admin.topup.repository.TopUpOwnerRepository;
import com.odeysys.admin.topup.repository.TopUpOwnerRepository.Branch;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.file.AttachmentStore;
import com.odeysys.common.topup.repository.TopUpLedgerRepository;
import com.odeysys.common.topup.repository.TopUpLedgerRepository.Balances;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * A cash top-up an admin enters for an agency or a branch (legacy {@code TopUpServiceImpl.processTopUp}). It is written
 * as paid, in the rows and layout of the portal's cash top-up, and waits for approval in the top-up list.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AddTopUpService {

    static final String DONE = "Your Top up has been processed successfully and send for approval!!";
    static final String NOT_ALLOWED = "Access denied: You are not authorized to perform this action.";
    static final String OVER_LIMIT = "Amount should not be more than topup limit amount.";
    static final String INVALID_AMOUNT = "Please enter a valid amount.";
    static final String SENT_ALREADY = "A top-up with this receipt number was sent already.";

    private static final int ORDER_TYPE_TOP_UP = 28;
    private static final int CASH = 1;
    private static final int PAYMENT_SUCCESS = 5;
    private static final String SUCCESS = "2";
    private static final String ALNUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TopUpOwnerRepository owners;
    private final TopUpLedgerRepository ledger;
    private final AttachmentStore attachments;
    private final AdminProperties properties;
    private final TransactionTemplate transaction;

    public TopUpMessage add(AdminSessionUser user, AddTopUpRequest request, String sessionId) {
        double amount = amount(request.amount());
        TopUpPaymentType type = TopUpPaymentType.of(request.paymentType())
                .filter(TopUpPaymentType.choices()::contains)
                .orElseThrow(() -> new BadRequestException("Invalid payment type: " + request.paymentType()));
        String agency = request.agencyId() == null || request.agencyId().isBlank() ? null : request.agencyId().trim();
        Branch branch = owners.findBranch(request.branchId(), TopUpScope.branchesOfUserId(user))
                .filter(found -> agency == null || owners.isAgencyOfBranch(agency, request.branchId()))
                .orElseThrow(() -> new ForbiddenException(NOT_ALLOWED));
        String organization = agency == null ? branch.code() : agency;
        String suffix = suffix();
        String orderId = (organization + "ORD" + suffix).toUpperCase(Locale.ROOT);
        String documentPath = attachments.store(request.docId().trim(), "TopUp", orderId);
        String receiptNo = request.receiptNumber().trim();
        transaction.executeWithoutResult(status -> {
            checkLimit(organization, receiptNo, amount);
            write(user, request, type, agency, branch, organization, orderId, suffix, amount, receiptNo, documentPath, sessionId);
        });
        log.info("[AddTopUpService][add] top-up of {} {} for {} sent for approval by user {}", amount, branch.currency(),
                organization, user.getUserId());
        return new TopUpMessage(DONE);
    }

    private static double amount(Double value) {
        if (value == null || value.isNaN() || value.isInfinite() || value <= 0) {
            throw new BadRequestException(INVALID_AMOUNT);
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** The wallet is locked first, so two requests of one organization run one after the other. */
    private void checkLimit(String organization, String receiptNo, double amount) {
        String limit = owners.lockTopUpLimit(organization).orElse("").trim();
        if (owners.hasOpenTopUp(organization, receiptNo)) {
            throw new ConflictException(SENT_ALREADY);
        }
        try {
            double max = limit.isEmpty() ? 0 : Double.parseDouble(limit);
            if (max > 0 && amount > max) {
                throw new ConflictException(OVER_LIMIT);
            }
        } catch (NumberFormatException e) {
            log.warn("[AddTopUpService][checkLimit] top-up limit of {} is not a number: {}", organization, limit);
        }
    }

    /** Legacy {@code processSavingForProducts} to {@code updateTransactionStatus} of a cash top-up that succeeded. */
    private void write(AdminSessionUser user, AddTopUpRequest request, TopUpPaymentType type, String agency, Branch branch,
                       String organization, String orderId, String suffix, double amount, String receiptNo,
                       String documentPath, String sessionId) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int userId = user.getUserId();
        String currency = branch.currency();
        String agencyColumn = agency == null ? "null" : agency;
        String prefix = properties.bookingRefPrefix();

        long orderPk = ledger.insertOrder(orderId, agencyColumn, branch.code(), ORDER_TYPE_TOP_UP, amount, currency, now, userId);
        ledger.insertOrderProductRef(orderPk, ORDER_TYPE_TOP_UP, now, userId);
        String tpRefNo = prefix + "-TOP-F" + suffix;
        long topUpId = ledger.insertTopUp(tpRefNo, orderId, agencyColumn, String.valueOf(request.branchId()),
                String.valueOf(userId), currency, amount, now, request.remarks() == null ? "" : request.remarks(), receiptNo);
        ledger.insertTopUpInvoice(topUpId, tpRefNo, amount, currency, now);
        String transactionId = prefix + "-TR" + suffix();
        long transactionPk = ledger.insertTransaction(orderId, transactionId, CASH, 0, ORDER_TYPE_TOP_UP, userId, amount, 0, 0,
                null, null, amount, currency, PAYMENT_SUCCESS, sessionId, now, 1, ledger.findBatchNumber(), documentPath);
        ledger.insertTransactionDetails(transactionPk, tpRefNo, now, userId, 1);

        ledger.updateTopUpStatus(SUCCESS, transactionId, now, userId, topUpId);
        ledger.updateTopUpInvoice(amount, transactionId, Integer.parseInt(SUCCESS), now, userId, topUpId);
        ledger.updateOrderStatus(Integer.parseInt(SUCCESS), now, orderPk);
        ledger.updateOrderProductRef(tpRefNo, transactionId, now, userId, orderPk);
        ledger.updateTransactionDetailsStatus(Integer.parseInt(SUCCESS), now, transactionPk);

        // As legacy: the entry shows the balances as if approved; the approval writes the real ones.
        int sequence = ledger.lockLastWalletAuditSeq(organization) + 1;
        Balances balances = ledger.findBalances(organization).orElse(new Balances(0, 0, 0, 0));
        ledger.insertWalletAudit(organization, sequence, CASH, now, amount, currency, balances.creditLimit(),
                balances.wallet() + amount, balances.topUp() + amount, balances.creditBalance(), transactionId,
                user.getUserType(), userId);
        ledger.insertAdvanceCredit(tpRefNo, organization, amount, now, String.valueOf(userId), "C", receiptNo, type.getType(), 0);
    }

    /** yyMMdd + 6 random letters and digits (legacy {@code getRandomIdForOrder}). */
    private static String suffix() {
        StringBuilder random = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            random.append(ALNUM.charAt(RANDOM.nextInt(ALNUM.length())));
        }
        return LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd")) + random;
    }
}
