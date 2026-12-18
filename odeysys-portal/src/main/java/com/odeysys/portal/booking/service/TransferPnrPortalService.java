package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingdetails.service.BookedPassengersService;
import com.odeysys.common.bookingdetails.service.BookedPassengersService.JourneyRef;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.offer.JourneyType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.repository.TransferPnrRepository;
import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import com.odeysys.portal.transferpnr.dto.PayTransferRequest;
import com.odeysys.portal.transferpnr.dto.TransferPnrViewResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Transfer PNR responses in the legacy shapes (the rules are in {@link TransferPnrService}). */
@Service
@RequiredArgsConstructor
public class TransferPnrPortalService {

    private final TransferPnrService service;
    private final SearchResponseMapper responseMapper;
    private final BookedPassengersService bookedPassengers;
    private final PaymentModePolicy paymentModes;
    private final BookingPaymentPortalService bookingPayment;
    private final HoldBookingPortalService holdBooking;

    /** {@code POST /v2/transfer-pnr/get-pnr-transfer-request}. */
    public TransferPnrViewResponse view(PortalSessionUser user, TransferPnrService.Caller caller, String pnr) {
        TransferPnrService.View view = service.view(caller, FlightSearchPortalService.searcher(user), pnr);
        PayAfterHoldService.Quote quote = view.quote();
        OffersResponse flight = responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), quote.repriced()),
                quote.tripType(), user.getRoundUpStatus(), user.getActualDecimalCount(), BigDecimal.ZERO);
        // Legacy callPayAfterHoldFareConfirm(...).getCurrentPrice(): no agent markup, whole amount.
        Money total = FareRecheckPortalService.priceWithExtras(
                FareConfirmationPortalService.total(quote.repriced(), BigDecimal.ZERO), quote.extras().doubleValue(),
                user.getAgencyCurrency(), quote.tripType(), user.getRoundUpStatus(), 0);
        // The request is still pending, so the booking is the sending agency's; the caller's right was checked above.
        BookedPassengersService.Result passengers = bookedPassengers.load(view.request().bookingRef(),
                view.request().fromAgency(), journeys(flight), user.getActualDecimalCount(), user.getRoundUpStatus());
        return new TransferPnrViewResponse(flight, view.requestOwner(), quote.token(), view.request().fromAgency(),
                view.request().toAgency(), Timestamp.valueOf(view.request().creationTime()).toString(), total,
                passengers.extras());
    }

    /**
     * {@code POST /v2/transfer-pnr/process-make-transfer-pnr} with the {@code FlightToken} of {@link #view}: the
     * caller's agency pays, with the payment checks of pay after hold.
     */
    public BookAndPayResponse pay(PortalSessionUser user, TransferPnrService.Caller caller, String flightToken,
                                  PayTransferRequest request, String sessionId) {
        if (flightToken == null || flightToken.isBlank() || request == null || request.paymentMethod() == null) {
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
        TransferPnrRepository.NewOwner owner = new TransferPnrRepository.NewOwner(user.getAgencyCode(),
                user.getBranchCode(), user.getUserId(), user.getEmail(), user.getAgencyCurrency());
        PayAfterHoldService.Paid paid = service.pay(caller, owner, searcher, payer, flightToken.trim(), mode,
                BigDecimal.valueOf(percent), redirect ? request.returnUrl().trim() : null,
                redirect && bookingPayment.allowedRedirect(request.cancelUrl()) ? request.cancelUrl().trim() : null);
        return BookingPaymentPortalService.response(paid.orderId(), paid.bookingRef(), paid.transactionId(),
                payer.currency(), mode, paid.session());
    }

    private static List<JourneyRef> journeys(OffersResponse flight) {
        OfferType offer = flight.offers().values().iterator().next();
        return offer.journeyReferenceIds().stream().map(id -> {
            JourneyType journey = flight.journeys().get(id);
            return new JourneyRef(id, List.copyOf(journey.segmentReferenceIds()));
        }).toList();
    }
}
