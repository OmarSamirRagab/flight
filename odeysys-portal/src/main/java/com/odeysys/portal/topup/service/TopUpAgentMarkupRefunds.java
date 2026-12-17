package com.odeysys.portal.topup.service;

import com.odeysys.common.bookingpayment.client.AgentMarkupRefunds;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.common.topup.model.TopUp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The agent's on-the-fly markup a Banque Misr card paid, given back as a top-up request for finance to approve: port of
 * legacy {@code OnFlyMarkupRefundProcessor}. Not ported: the PDF receipt legacy generated and attached.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpAgentMarkupRefunds implements AgentMarkupRefunds {

    /** Legacy {@code Constants.ON_FLY_MARKUP_REMARKS}. */
    static final String REMARKS = "Auto Refund for On Fly Markup commission B_ref: ";
    /** Legacy {@code PaymentType.OnFlyMarkup_Refund}. */
    static final String PAYMENT_TYPE = "OnFlyMarkupRefund";

    private final TopUpLedger ledger;

    @Override
    @Transactional
    public void refund(Payer payer, String bookingRef, BigDecimal markup) {
        PortalSessionUser user = currentUser(payer);
        String receiptNo = "Admin-" + ThreadLocalRandom.current().nextInt(10_000, 100_000);
        TopUp topUp = ledger.start(user, markup.doubleValue(), 0, null, TopUpPaymentService.BANQUE_MISR, receiptNo,
                REMARKS + bookingRef, null, payer.sessionId());
        ledger.finish(user, topUp, true, TopUpPaymentService.BANQUE_MISR, receiptNo, PAYMENT_TYPE, 0);
        log.info("[TopUpAgentMarkupRefunds][refund] booking={} top-up={} amount={}", bookingRef, topUp.tpRefNo(),
                markup);
    }

    /** The bank confirmation runs in the request of the agent who pays. */
    private static PortalSessionUser currentUser(Payer payer) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof PortalSessionUser user
                && user.getUserId() == payer.userId()) {
            return user;
        }
        throw new IllegalStateException("The paying agent is not the logged-in user");
    }
}
