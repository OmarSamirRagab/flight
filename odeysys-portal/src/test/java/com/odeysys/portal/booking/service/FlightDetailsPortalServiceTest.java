package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository.PassengerName;
import com.odeysys.common.bookingdetails.service.BookedPassengersService;
import com.odeysys.common.bookingdetails.service.BookedPassengersService.JourneyRef;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FlightDetailsPortalServiceTest {

    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .roundUpStatus(1).actualDecimalCount(2).build();

    private final PayAfterHoldQuoteStore quotes = mock(PayAfterHoldQuoteStore.class);
    private final HeldBookingRepository heldBookings = mock(HeldBookingRepository.class);
    private final PassengerDetailsPortalService confirmedFlights = mock(PassengerDetailsPortalService.class);
    private final SearchResponseMapper mapper = mock(SearchResponseMapper.class);
    private final BookedPassengersService booked = mock(BookedPassengersService.class);
    private final FlightDetailsPortalService service = new FlightDetailsPortalService(quotes, heldBookings,
            confirmedFlights, mapper, booked);
    private final FlightOffer offer = mock(FlightOffer.class);

    @BeforeEach
    void setUp() {
        OffersResponse offers = new OffersResponse(Map.of(), Map.of("J2", new JourneyType("DXB", "CAI", 0,
                List.of("S3"), "Y"), "J1", new JourneyType("CAI", "DXB", 1, List.of("S1", "S2"), "Y")), Map.of(),
                Map.of(), Map.of("O", new OfferType(List.of("J1", "J2"), List.of(), null, null)), "RoundTrip");
        when(mapper.mapOffers(any(), any(), anyInt(), anyInt(), any())).thenReturn(offers);
        when(booked.load(any(), any(), any(), anyInt(), anyInt())).thenReturn(new BookedPassengersService.Result(
                List.of(new PassengerName("Ali Hassan", 1, 0)), new PassengerInfo("BR-1", null, null, null)));
    }

    @Test
    void showsTheQuotedOfferOfAHeldBooking() {
        when(quotes.find("TOK", "AGN1", 7)).thenReturn(Optional.of(new PayAfterHoldQuoteStore.Quote(7, "AGN1", 5L,
                offer, new BigDecimal("4"))));
        HeldBookingRepository.Book book = mock(HeldBookingRepository.Book.class);
        when(book.tripType()).thenReturn(2);
        when(heldBookings.findBook(5L)).thenReturn(Optional.of(book));

        FlightDetailsPortalService.Response response = service.details(USER,
                new FlightDetailsPortalService.Request("TOK", "BR-1"));

        verify(mapper).mapOffers(any(), eq(TripType.ROUND_TRIP), eq(1), eq(2), eq(new BigDecimal("4")));
        verify(booked).load("BR-1", "AGN1", List.of(new JourneyRef("J1", List.of("S1", "S2")),
                new JourneyRef("J2", List.of("S3"))), 2, 1);
        verifyNoInteractions(confirmedFlights);
        assertThat(JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build()
                .valueToTree(response).propertyNames()).containsExactly("flight", "passenger", "passengerInfo");
    }

    @Test
    void acceptsTheTokenOfFareConfirmation() {
        when(quotes.find(any(), any(), anyInt())).thenReturn(Optional.empty());
        ConfirmedFlight flight = mock(ConfirmedFlight.class);
        when(flight.offer()).thenReturn(offer);
        when(flight.tripType()).thenReturn(TripType.ONE_WAY);
        when(confirmedFlights.load(USER, "TOK")).thenReturn(flight);

        service.details(USER, new FlightDetailsPortalService.Request("TOK", null));

        verify(mapper).mapOffers(any(), eq(TripType.ONE_WAY), eq(1), eq(2), eq(BigDecimal.ZERO));
    }

    @Test
    void anUnknownTokenIsGone() {
        when(quotes.find(any(), any(), anyInt())).thenReturn(Optional.empty());
        when(confirmedFlights.load(USER, "OLD")).thenThrow(ConfirmedFlightLoader.gone());

        assertThatThrownBy(() -> service.details(USER, new FlightDetailsPortalService.Request("OLD", "BR-1")))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(410));
        verifyNoInteractions(booked);
    }
}
