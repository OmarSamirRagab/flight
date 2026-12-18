package com.odeysys.admin.topup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.topup.dto.CheckPaymentRequest;
import com.odeysys.admin.topup.dto.PaymentStatus;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.topup.client.FawryClient;
import com.odeysys.common.topup.model.FawryPayment;
import com.odeysys.common.topup.service.FawryPaymentService;
import com.odeysys.common.topup.service.FawryPaymentService.Settlement;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Asks Fawry about a top-up whose payment is pending (legacy {@code TopUpServiceOnline.checkPaymentStatus}), for when
 * Fawry's callback did not arrive. A paid one then waits for approval, an unpaid one whose time is over expires.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpPaymentCheckService {

    static final String WRONG_AMOUNT = "Fawry reports another amount than the top-up's. Nothing was changed.";
    static final String NOT_POSSIBLE = "The payment is paid at Fawry but could not be recorded for this top-up.";

    private final FawryPaymentService payments;
    private final FawryClient fawry;
    private final TopUpApprovalRepository topUps;

    public PaymentStatus check(AdminSessionUser user, CheckPaymentRequest request) {
        Integer branchesOfUserId = TopUpScope.branchesOfUserId(user);
        FawryPayment payment = payments.findByTopUp(request.topUpRefNumber().trim())
                .filter(found -> branchesOfUserId == null || topUps.isInBranches(found.organization(), branchesOfUserId))
                .orElseThrow(() -> new NotFoundException("Online Details Not found !"));
        FawryClient.Status status = fawry.status(payment.merchantReference());
        if (!status.known()) {
            throw new BadRequestException(status.message());
        }
        Settlement settlement = payments.settle(payment, status);
        if (settlement == Settlement.WRONG_AMOUNT) {
            throw new ConflictException(WRONG_AMOUNT);
        }
        if (settlement == Settlement.NOT_POSSIBLE) {
            throw new ConflictException(NOT_POSSIBLE);
        }
        boolean changed = settlement == Settlement.SETTLED
                || "EXPIRED".equalsIgnoreCase(status.orderStatus()) && payments.expire(payment);
        log.info("[TopUpPaymentCheckService][check] top-up {}: {}, changed={}, by user {}", payment.tpRefNo(), status.orderStatus(),
                changed, user.getUserId());
        return new PaymentStatus(status.orderStatus(), status.fawryRefNumber(), null, payment.merchantReference(), changed);
    }
}
