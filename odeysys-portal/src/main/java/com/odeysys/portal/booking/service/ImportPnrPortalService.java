package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.service.ImportPnrPayService;
import com.odeysys.common.importpnr.service.ImportPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.booking.dto.ImportPnrResponse;
import com.odeysys.portal.booking.dto.PayImportPnrRequest;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code POST /v2/booking/search-pnr}, {@code import-pnr-pricing} and {@code pay-import-pnr} (legacy
 * {@code ImportPnrServicePortalV2Impl}). Suppliers are reached through connector beans; a supplier without one ends in
 * a clean conflict that names it.
 */
@Service
@RequiredArgsConstructor
public class ImportPnrPortalService {

    static final String MSG_NOT_AUTHORIZED = "Not authorized";
    static final String MSG_PNR_REQUIRED = "PNR IS REQUIRED !";
    static final String MSG_PCC_REQUIRED = "PCC IS REQUIRED !";
    static final String MSG_TICKETING_TYPE = "Only automatic ticketing is available for an imported PNR.";
    /** Legacy {@code ImportTicketingType.AUTO}. */
    private static final int AUTO = 0;
    /** Legacy {@code TitleDto}; any other title failed the whole import. */
    private static final Set<String> TITLES = Set.of("MR", "MRS", "MS", "MISS", "MSTR", "INFANT");

    private final ImportPnrService imports;
    private final ImportPnrPayService payments;
    private final SearchResponseMapper responseMapper;
    private final PaymentModePolicy paymentModes;
    private final BookingPaymentPortalService bookingPayment;
    private final HoldBookingPortalService holdBooking;

    public ImportPnrResponse search(PortalSessionUser user, SearchPnrRequest request) {
        allowed(user);
        if (request == null || request.pnr() == null || request.pnr().isBlank()) {
            throw new BadRequestException(MSG_PNR_REQUIRED);
        }
        if (request.pccId() == null) {
            throw new BadRequestException(MSG_PCC_REQUIRED);
        }
        ImportPnrService.Imported imported = imports.search(FlightSearchPortalService.searcher(user),
                user.getBranchCode(), request.pnr(), request.pccId());
        ImportPnrSession session = imported.session();
        return ImportPnrResponse.of(offers(user, session),
                session.pnr().passengers().stream().map(ImportPnrPortalService::passenger).toList(),
                imported.token(), session.pnr().ticketed());
    }

    /**
     * The supplier's fare before and now, without the agency's charges, as legacy; the repriced offer only when the fare
     * changed.
     */
    public FareConfirmationResponse pricing(PortalSessionUser user, String token, Integer ticketingType) {
        allowed(user);
        String checked = token(token);
        automatic(ticketingType);
        ImportPnrService.Recheck recheck = imports.recheck(FlightSearchPortalService.searcher(user), checked);
        BigDecimal now = recheck.session().flight().offer().price().total();
        int change = now.compareTo(recheck.before());
        return new FareConfirmationResponse(money(user, recheck.before()), money(user, now),
                change > 0 ? FareConfirmationPortalService.FARE_UP : change < 0
                        ? FareConfirmationPortalService.FARE_DOWN : FareConfirmationPortalService.FARE_EQUAL,
                change == 0 ? null : offers(user, recheck.session()), null, checked);
    }

    /** Legacy {@code payImport}: charges the agency or opens the bank page, and has the PNR ticketed. */
    public BookAndPayResponse pay(PortalSessionUser user, String token, PayImportPnrRequest request,
                                  String sessionId) {
        allowed(user);
        String checked = token(token);
        if (request == null) {
            throw new BadRequestException(BookingPaymentPortalService.MSG_METHOD_REQUIRED);
        }
        automatic(request.ticketingType());
        PaymentMode mode = BookingPaymentPortalService.mode(request.paymentMethod());
        paymentModes.requireAllowed(user, mode.id(), false);
        Double shown = request.paymentMethod().surCharge();
        double percent = paymentModes.chargePercent(user, mode.id(), shown == null ? Double.valueOf(0) : shown);
        boolean redirect = mode == PaymentMode.CREDIT_AGRICOLE;
        if (redirect && !bookingPayment.allowedRedirect(request.returnUrl())) {
            throw LegacyApiException.badRequest(BookingPaymentPortalService.MSG_RETURN_URL);
        }
        BookingAgent agent = holdBooking.agent(user);
        Payer payer = BookingPaymentPortalService.payer(user, agent, sessionId);
        ImportPnrPayService.Placed placed = payments.pay(new ImportPnrPayService.Request(checked, agent, payer, mode,
                BigDecimal.valueOf(percent), request.sendBookingConfirmationEmail(),
                redirect ? request.returnUrl().trim() : null,
                redirect && bookingPayment.allowedRedirect(request.cancelUrl()) ? request.cancelUrl().trim() : null));
        return BookingPaymentPortalService.response(placed.orderId(), placed.bookingRef(), placed.transactionId(),
                payer.currency(), mode, placed.session());
    }

    private static String token(String token) {
        if (token == null || token.isBlank()) {
            throw new LegacyErrorModelException(400, PassengerDetailsPortalService.MSG_INVALID_PARAMS);
        }
        return token.trim();
    }

    /** The portal only imports for automatic ticketing; ticketing with the fare stored on the PNR is not ported. */
    private static void automatic(Integer ticketingType) {
        if (ticketingType != null && ticketingType != AUTO) {
            throw LegacyApiException.badRequest(MSG_TICKETING_TYPE);
        }
    }

    /** Legacy {@code createMoneyDto}: up to a whole unit when the agency rounds up, else half up to its decimals. */
    private static Money money(PortalSessionUser user, BigDecimal amount) {
        return FareConfirmationPortalService.price(amount.doubleValue(), user.getAgencyCurrency(),
                TripType.ROUND_TRIP, user.getRoundUpStatus(), user.getActualDecimalCount());
    }

    private OffersResponse offers(PortalSessionUser user, ImportPnrSession session) {
        return responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), session.flight().offer()),
                session.flight().tripType(), user.getRoundUpStatus(), user.getActualDecimalCount(), BigDecimal.ZERO);
    }

    private static ImportPnrResponse.Passenger passenger(ImportedPnr.Passenger passenger) {
        String title = passenger.title() == null ? "" : passenger.title().trim().toUpperCase(Locale.ROOT);
        return new ImportPnrResponse.Passenger(TITLES.contains(title) ? title : null,
                new ImportPnrResponse.Name(passenger.firstName(), null, passenger.lastName()),
                passenger.birthDate() == null ? null : passenger.birthDate().toString(), passenger.type().name(),
                passenger.age());
    }

    /** Legacy {@code importPnrAllowed}: the agency's {@code TT_ORGANIZATION.IMPORT_PNR}. */
    private static void allowed(PortalSessionUser user) {
        if (user == null || !user.isImportPnr()) {
            throw new LegacyErrorModelException(401, MSG_NOT_AUTHORIZED);
        }
    }
}
