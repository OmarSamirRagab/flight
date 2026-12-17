package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingdetails.service.BookedPassengersService;
import com.odeysys.common.bookingdetails.service.BookedPassengersService.JourneyRef;
import com.odeysys.common.flight.service.PayAfterHoldService;
import com.odeysys.common.transferpnr.service.TransferPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.dto.JourneyType;
import com.odeysys.portal.flight.dto.Money;
import com.odeysys.portal.flight.dto.OfferType;
import com.odeysys.portal.flight.dto.OffersResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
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

    private static List<JourneyRef> journeys(OffersResponse flight) {
        OfferType offer = flight.offers().values().iterator().next();
        return offer.journeyReferenceIds().stream().map(id -> {
            JourneyType journey = flight.journeys().get(id);
            return new JourneyRef(id, List.copyOf(journey.segmentReferenceIds()));
        }).toList();
    }
}
