package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldFareConfirmResponse;
import com.odeysys.portal.booking.dto.PayAfterHoldRequest;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * {@code POST /v2/bookingDetails2/fare-confirm-for-pay-after-hold} and {@code pay-after-hold}. Prices are legacy
 * {@code calculateTotalUpdatedPriceAsMoneyWithSSR}: old and current with 0 decimals, the amount after hold with the
 * agency's decimals and, for an agency agent, without the agency and agent markups.
 */
@Service
@RequiredArgsConstructor
public class PayAfterHoldPortalService {

    static final String MSG_FLIGHT_ID = "flightId is required.";

    private final PayAfterHoldService service;
    private final SearchResponseMapper responseMapper;
    private final PaymentModePolicy paymentModes;
    private final BookingPaymentPortalService bookingPayment;
    private final HoldBookingPortalService holdBooking;

    public PayAfterHoldFareConfirmResponse fareConfirm(PortalSessionUser user, PayAfterHoldRequest request) {
        check(user, request);
        PayAfterHoldService.Quote quote = service.quote(FlightSearchPortalService.searcher(user), request.flightId());
        TripType tripType = quote.tripType();
        BigDecimal agentMarkup = quote.book().agentMarkup();
        String currency = user.getAgencyCurrency();
        double extras = quote.extras().doubleValue();
        Money oldPrice = money(FareConfirmationPortalService.total(quote.stored(), agentMarkup), extras, currency,
                tripType, user.getRoundUpStatus(), 0);
        Money currentPrice = money(FareConfirmationPortalService.total(quote.repriced(), agentMarkup), extras, currency,
                tripType, user.getRoundUpStatus(), 0);
        double afterHold = FareConfirmationPortalService.total(quote.repriced(), agentMarkup);
        if (user.getAgentId() != null) {
            afterHold -= agentMarkup.doubleValue() + quote.repriced().pricing().agencyMarkup().doubleValue();
        }
        int fareStatus = FareConfirmationPortalService.fareStatus(oldPrice.amount(), currentPrice.amount());
        OffersResponse flight = fareStatus == FareConfirmationPortalService.FARE_EQUAL ? null
                : responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), quote.repriced()), tripType,
                user.getRoundUpStatus(), user.getActualDecimalCount(), agentMarkup);
        return new PayAfterHoldFareConfirmResponse(oldPrice, currentPrice, fareStatus, flight, null, quote.token(),
                money(afterHold, extras, currency, tripType, user.getRoundUpStatus(), user.getActualDecimalCount()));
    }

    public BookAndPayResponse pay(PortalSessionUser user, String flightToken, PayAfterHoldRequest request,
                                  String sessionId) {
        check(user, request);
        if (flightToken == null || flightToken.isBlank()) {
            throw new LegacyErrorModelException(400, PassengerDetailsPortalService.MSG_INVALID_PARAMS);
        }
        PaymentMode mode = BookingPaymentPortalService.mode(request.paymentMethod());
        paymentModes.requireAllowed(user, mode.id(), false);
        Double shown = request.paymentMethod().surCharge();
        double percent = paymentModes.chargePercent(user, mode.id(), shown == null ? Double.valueOf(0) : shown);
        boolean redirect = mode == PaymentMode.CREDIT_AGRICOLE;
        if (redirect && !bookingPayment.allowedRedirect(request.returnUrl())) {
            throw LegacyApiException.badRequest(BookingPaymentPortalService.MSG_RETURN_URL);
        }
        FlightSearchService.Searcher searcher = FlightSearchPortalService.searcher(user);
        Payer payer = BookingPaymentPortalService.payer(user, holdBooking.agent(user), sessionId);
        PayAfterHoldService.Paid paid = service.pay(searcher, payer, flightToken.trim(), request.flightId(), mode,
                BigDecimal.valueOf(percent), redirect ? request.returnUrl().trim() : null,
                redirect && bookingPayment.allowedRedirect(request.cancelUrl()) ? request.cancelUrl().trim() : null);
        return BookingPaymentPortalService.response(paid.orderId(), paid.bookingRef(), paid.transactionId(),
                payer.currency(), mode, paid.session());
    }

    private static void check(PortalSessionUser user, PayAfterHoldRequest request) {
        if (!FlightSearchPortalService.sellsFlights(user)) {
            throw new LegacyErrorModelException(401, FlightSearchPortalService.MSG_SESSION_EXPIRED);
        }
        if (request == null || request.flightId() == null) {
            throw new BadRequestException(MSG_FLIGHT_ID);
        }
    }

    /** Legacy {@code calculateTotalUpdatedPriceAsMoneyWithSSR}. */
    private static Money money(double total, double extras, String currency, TripType tripType, int roundUpStatus, int decimals) {
        return FareRecheckPortalService.priceWithExtras(total, extras, currency, tripType, roundUpStatus, decimals);
    }

    static double total(FlightOffer offer, BigDecimal agentMarkup) {
        return FareConfirmationPortalService.total(offer, agentMarkup);
    }
}
