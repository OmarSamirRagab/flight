package com.odeysys.portal.reissue.service;

import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.service.ReissueBookService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.service.BookingPaymentPortalService;
import com.odeysys.portal.booking.service.HoldBookingPortalService;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * {@code POST /v2/reissue/{bookingRef}/book} for the portal: the payment method and the bank charge as book and pay
 * checks them, then {@link ReissueBookService}. Answers like book and pay (legacy did the same).
 */
@Service
@RequiredArgsConstructor
public class ReissueBookPortalService {

    private final ReissueBookService books;
    private final PaymentModePolicy paymentModes;
    private final HoldBookingPortalService holdBooking;
    private final BookingPaymentPortalService bookingPayment;

    /** Legacy {@code ReissuePayRequest}: no amount and no passengers, both come from the server. */
    public record PayRequest(BookAndPayRequest.PaymentChoice paymentMethod, boolean sendBookingConfirmationEmail,
                             String returnUrl, String cancelUrl) {}

    public BookAndPayResponse book(PortalSessionUser user, String bookingRef, String flightToken, PayRequest request,
                                   ReissueActor actor, String sessionId) {
        PaymentMode mode = BookingPaymentPortalService.mode(request == null ? null : request.paymentMethod());
        paymentModes.requireAllowed(user, mode.id(), false);
        Double shown = request.paymentMethod().surCharge();
        double percent = paymentModes.chargePercent(user, mode.id(), shown == null ? Double.valueOf(0) : shown);
        boolean redirect = mode == PaymentMode.CREDIT_AGRICOLE;
        if (redirect && !bookingPayment.allowedRedirect(request.returnUrl())) {
            throw LegacyApiException.badRequest(BookingPaymentPortalService.MSG_RETURN_URL);
        }
        BookingAgent agent = holdBooking.agent(user);
        Payer payer = BookingPaymentPortalService.payer(user, agent, sessionId);
        ReissueBookService.Placed placed = books.book(bookingRef, flightToken, new ReissueBookService.Payment(mode,
                BigDecimal.valueOf(percent), request.sendBookingConfirmationEmail(),
                redirect ? request.returnUrl().trim() : null,
                redirect && bookingPayment.allowedRedirect(request.cancelUrl()) ? request.cancelUrl().trim() : null),
                actor, agent, payer);
        return BookingPaymentPortalService.response(placed.orderId(), placed.bookingRef(), placed.transactionId(),
                payer.currency(), mode, placed.session());
    }
}
