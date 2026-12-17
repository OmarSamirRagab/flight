package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.config.WebProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.BookAndPayService;
import com.odeysys.common.flight.service.PassengerDetailsService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BankConfirmRequest;
import com.odeysys.portal.booking.dto.BankConfirmResponse;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.PaymentMethodResponse;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URI;

/**
 * {@code POST /v2/booking/book-and-pay} and {@code POST /v2/booking/bank/confirm}. The request chooses the payment
 * method and names the passengers; the flight, the prices and the bank charge come from the server.
 */
@Service
@RequiredArgsConstructor
public class BookingPaymentPortalService {

    /** Legacy view names, sent as {@code redirectUrl}. */
    static final String VIEW_CONFIRMATION = "redirect:/flight/bookingConfirmation";
    static final String VIEW_PAYMENT_FORM = "redirect:/flight/paymentForm";
    static final String MSG_METHOD_REQUIRED = "Payment method is required.";
    static final String MSG_METHOD_NOT_AVAILABLE = "This payment method is not available for your agency.";
    public static final String MSG_RETURN_URL = "A returnUrl on the calling site is required for this payment method.";

    private final PassengerDetailsPortalService passengerDetails;
    private final HoldBookingPortalService holdBooking;
    private final PaymentModePolicy paymentModes;
    private final BookAndPayService bookAndPay;
    private final BookingPaymentEngine engine;
    private final WebProperties webProperties;
    private final SelectedExtrasService selectedExtrasService;

    public BookAndPayResponse bookAndPay(PortalSessionUser user, String flightToken, BookAndPayRequest request,
                                         String sessionId) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        if (request == null || request.passengers() == null || request.passengers().isEmpty()) {
            throw AddPaxPortalService.passengersRequired();
        }
        SelectedExtras extras = selectedExtrasService.forBooking(flightToken.trim(), flight,
                AncillaryPortalService.quotes(request.passengers()));
        PaymentMode mode = mode(request.paymentMethod());
        paymentModes.requireAllowed(user, mode.id(), false);
        Double shown = request.paymentMethod().surCharge();
        double percent = paymentModes.chargePercent(user, mode.id(), shown == null ? Double.valueOf(0) : shown);
        boolean redirect = mode == PaymentMode.CREDIT_AGRICOLE;
        if (redirect && !allowedRedirect(request.returnUrl())) {
            throw LegacyApiException.badRequest(MSG_RETURN_URL);
        }
        BookingAgent agent = holdBooking.agent(user);
        Payer payer = payer(user, agent, sessionId);
        BookAndPayService.Placed placed = bookAndPay.bookAndPay(new BookAndPayService.Request(flightToken.trim(),
                flight, AddPaxPortalService.toInputs(request.passengers()), request.sendBookingConfirmationEmail(),
                agent, ruleAgent(user), payer, mode, BigDecimal.valueOf(percent),
                redirect ? request.returnUrl().trim() : null,
                redirect && allowedRedirect(request.cancelUrl()) ? request.cancelUrl().trim() : null, extras));
        return response(placed.orderId(), placed.bookingRef(), placed.transactionId(), payer.currency(), mode,
                placed.session());
    }

    public BankConfirmResponse confirm(PortalSessionUser user, BankConfirmRequest request, String sessionId) {
        if (request == null) {
            throw new BadRequestException(PassengerDetailsPortalService.MSG_INVALID_PARAMS);
        }
        BookingPaymentEngine.BankConfirmation confirmation = engine.confirmBankPayment(
                payer(user, holdBooking.agent(user), sessionId), request.txnref(), request.resultIndicator(),
                request.pgName());
        return new BankConfirmResponse(confirmation.orderId(), confirmation.bookingRef());
    }

    /** The answer of every flow that pays a booking; {@code session} null when the wallet paid. */
    public static BookAndPayResponse response(String orderId, String bookingRef, String transactionId, String currency,
                                       PaymentMode mode, BankGateway.Session session) {
        if (session == null) {
            return new BookAndPayResponse(orderId, bookingRef, VIEW_CONFIRMATION, null);
        }
        PaymentMethodResponse bank = mode == PaymentMode.BANQUE_MISR
                // Legacy String.valueOf(double): 112.50 is sent as "112.5".
                ? new PaymentMethodResponse(new PaymentMethodResponse.BankMisr(session.merchant(), session.sessionId(),
                orderId, transactionId, currency, String.valueOf(Double.parseDouble(session.amount()))), null)
                : new PaymentMethodResponse(null, new PaymentMethodResponse.BankGateway(mode.id(), mode.gatewayName(),
                session.merchant(), session.sessionId(), orderId, transactionId, currency, session.amount(),
                session.checkoutScriptUrl()));
        return new BookAndPayResponse(orderId, bookingRef, VIEW_PAYMENT_FORM, bank);
    }

    public static Payer payer(PortalSessionUser user, BookingAgent agent, String sessionId) {
        return new Payer(user.getUserId(), user.getUserType(), user.getAgencyCode(), user.getAgencyCurrency(),
                user.getBookingFrom(), user.getRoundUpStatus(), user.getActualDecimalCount(),
                agent.bookingRefPrefix(), sessionId, agent.instanceId());
    }

    public static PaymentMode mode(BookAndPayRequest.PaymentChoice choice) {
        if (choice == null || choice.id() == null) {
            throw new BadRequestException(MSG_METHOD_REQUIRED);
        }
        return PaymentMode.of(choice.id()).orElseThrow(() -> new BadRequestException(MSG_METHOD_NOT_AVAILABLE));
    }

    private static PassengerDetailsService.Agent ruleAgent(PortalSessionUser user) {
        return new PassengerDetailsService.Agent(user.getAgencyCode(), user.getBranchCode(), user.getAgentId(),
                user.getBranchId(), user.getBookingFrom(), user.getEmail(), user.getPhoneNumber(), true);
    }

    /** Only the frontend's own origins: the bank must not be used to send a customer somewhere else. */
    public boolean allowedRedirect(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            return uri.getHost() != null
                    && webProperties.allowedOrigins().contains(uri.getScheme() + "://" + uri.getAuthority());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
