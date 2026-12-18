package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository.PassengerName;
import com.odeysys.common.bookingdetails.service.BookedPassengersService;
import com.odeysys.common.bookingdetails.service.BookedPassengersService.JourneyRef;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.JourneyType;
import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.repository.PayAfterHoldQuoteStore;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code POST /v2/booking/flight-details}: the flight and the passengers My Bookings shows before a held booking is
 * paid. Port of legacy {@code PaxDetailsImpl.getFlightDetails}. The token is the one of
 * {@code fare-confirm-for-pay-after-hold}; a flight token of fare confirmation works too, as in legacy.
 */
@Service
@RequiredArgsConstructor
public class FlightDetailsPortalService {

    private final PayAfterHoldQuoteStore quotes;
    private final HeldBookingRepository heldBookings;
    private final PassengerDetailsPortalService confirmedFlights;
    private final SearchResponseMapper responseMapper;
    private final BookedPassengersService bookedPassengers;

    /** Legacy {@code FlightDetailsRequestDto}. */
    public record Request(String token, String bookingRefNo) {}

    /** Legacy {@code FlightDetailsResponseDto}. */
    public record Response(OffersResponse flight, List<PassengerName> passenger, PassengerInfo passengerInfo) {}

    private record Shown(FlightOffer offer, TripType tripType, BigDecimal agentMarkup) {}

    public Response details(PortalSessionUser user, Request request) {
        String token = request == null ? null : request.token();
        Shown shown = quoted(user, token).orElseGet(() -> confirmed(user, token));
        OffersResponse flight = responseMapper.mapOffers(Map.of(UUID.randomUUID().toString(), shown.offer()),
                shown.tripType(), user.getRoundUpStatus(), user.getActualDecimalCount(), shown.agentMarkup());
        BookedPassengersService.Result booked = bookedPassengers.load(request.bookingRefNo(), user.getAgencyCode(),
                journeys(flight), user.getActualDecimalCount(), user.getRoundUpStatus());
        return new Response(flight, booked.passengers(), booked.extras());
    }

    private Optional<Shown> quoted(PortalSessionUser user, String token) {
        return quotes.find(token, user.getAgencyCode(), user.getUserId()).map(quote -> {
            int tripType = heldBookings.findBook(quote.flightBookId()).map(HeldBookingRepository.Book::tripType)
                    .orElseThrow(ConfirmedFlightLoader::gone);
            return new Shown(quote.offer(), Optional.ofNullable(TripType.fromLabel(String.valueOf(tripType)))
                    .orElse(TripType.ONE_WAY), markup(quote.agentMarkup()));
        });
    }

    private Shown confirmed(PortalSessionUser user, String token) {
        ConfirmedFlight flight = confirmedFlights.load(user, token);
        return new Shown(flight.offer(), flight.tripType(), markup(flight.agentMarkup()));
    }

    private static BigDecimal markup(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private static List<JourneyRef> journeys(OffersResponse flight) {
        OfferType offer = flight.offers().values().iterator().next();
        return offer.journeyReferenceIds().stream().map(id -> {
            JourneyType journey = flight.journeys().get(id);
            return new JourneyRef(id, List.copyOf(journey.segmentReferenceIds()));
        }).toList();
    }
}
