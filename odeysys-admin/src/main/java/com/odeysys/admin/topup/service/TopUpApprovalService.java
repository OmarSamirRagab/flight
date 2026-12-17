package com.odeysys.admin.topup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.dto.TopUpMessage;
import com.odeysys.admin.topup.model.TopUpCredit;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository.StoredTopUp;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.bookingpayment.repository.WalletRepository.Wallet;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Approving a top-up puts its money into the wallet of the agency or branch. */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpApprovalService {

    static final String NOT_PENDING = "This top-up is not waiting for approval.";
    static final String NO_WALLET = "Failure to approve the Topup!";

    private static final int APPROVE = 1;

    private final TopUpApprovalRepository topUps;
    private final WalletRepository wallets;
    private final TransactionTemplate transaction;

    public TopUpMessage decide(AdminSessionUser user, TopUpActionRequest request) {
        boolean approved = request.status() == APPROVE;
        transaction.executeWithoutResult(status -> store(user, request, approved));
        log.info("[TopUpApprovalService][decide] top-up {} {} by user {}", request.refNo(), approved ? "approved" : "rejected",
                user.getUserId());
        return new TopUpMessage(approved ? "Top Up Approved" : "Top Up Rejected");
    }

    private void store(AdminSessionUser user, TopUpActionRequest request, boolean approved) {
        StoredTopUp topUp = topUps.lock(request.refNo().trim(), TopUpScope.branchesOfUserId(user))
                .orElseThrow(() -> new NotFoundException("Top-up " + request.refNo() + " not found."));
        if (!topUp.isPending()) {
            throw new ConflictException(NOT_PENDING);
        }
        LocalDateTime now = LocalDateTime.now();
        if (approved) {
            credit(topUp, user.getUserId(), now);
        }
        topUps.decide(topUp.refNo(), approved, request.remark(), user.getUserAlias(), now);
    }

    private void credit(StoredTopUp topUp, int userId, LocalDateTime now) {
        Wallet before = wallets.lock(topUp.organization()).orElseThrow(() -> new ConflictException(NO_WALLET));
        if (topUp.amount() == null || topUp.amount().signum() <= 0) {
            throw new ConflictException(NO_WALLET);
        }
        TopUpCredit credit = TopUpCredit.of(topUp.amount(), before.outstanding(), before.topUp());
        BigDecimal outstanding = before.outstanding().subtract(credit.settled());
        boolean unblock = outstanding.compareTo(BigDecimal.valueOf(before.outstandingThreshold())) <= 0;
        topUps.credit(topUp, credit, unblock, userId, now);
        topUps.insertSettlement(topUp, credit, now);
        Wallet after = wallets.find(topUp.organization()).orElseThrow();
        if (topUp.transactionId() != null && !topUps.updateWalletAudit(topUp, after, userId, now)) {
            topUps.insertWalletAudit(topUp, wallets.lockLastAuditSequence(topUp.organization()) + 1, after, userId, now);
        }
    }
}
