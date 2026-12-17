package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository.PassengerName;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.bookingdetails.service.BookedPassengersService.JourneyRef;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookedPassengersServiceTest {

    private static final List<JourneyRef> JOURNEYS = List.of(new JourneyRef("J1", List.of("S1", "S2")));

    private final BookedPassengerRepository repository = mock(BookedPassengerRepository.class);
    private final BookingDetailsRepository bookings = mock(BookingDetailsRepository.class);
    private final BookedPassengersService service = new BookedPassengersService(repository, bookings);

    @BeforeEach
    void setUp() {
        when(repository.orderId("BR-1")).thenReturn(Optional.of("ORD1"));
        when(repository.passengerNames("BR-1")).thenReturn(List.of(new PassengerName("Ali Hassan", 1, 0)));
        when(bookings.flightBooks("ORD1")).thenReturn(List.of(new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI",
                "DXB", 1, 1, 3, 0, "EGP", null, null, 7, "NDCGal", false, null)));
        when(bookings.passengers(any())).thenReturn(List.of(new PassengerRow(5, "BR-1", 1, 1, "Ali", null, "Hassan", 30,
                1, 0, 1, null, null, null, null, null, null, null, null, 0, 0, 0, null)));
    }

    @Test
    void extrasPointToTheShownFlights() {
        when(bookings.ssrs(any())).thenReturn(List.of(meal(1, 2), meal(1, 3), meal(2, 1)));

        PassengerInfo info = service.load("BR-1", "AGN1", JOURNEYS, 0, 1).extras();

        assertThat(info.passengerInfoList().getFirst().passengerSSrList())
                .extracting(PassengerInfo.Ssr::journeyRef, PassengerInfo.Ssr::segmentRef)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("J1", "S2"),
                        org.assertj.core.groups.Tuple.tuple("J1", null),
                        org.assertj.core.groups.Tuple.tuple(null, null));
        assertThat(info.passengerSSrSummary().mealValue()).hasToString("30.00");
    }

    @Test
    void withoutAReferenceThereAreNoPassengers() {
        BookedPassengersService.Result result = service.load(null, "AGN1", JOURNEYS, 2, 1);

        assertThat(result.passengers()).isEmpty();
        assertThat(result.extras()).isEqualTo(new PassengerInfo(null, null, null, null));
    }

    @Test
    void otherAgencysAndUnknownBookingsAreRefused() {
        assertUnauthorized("BR-1", "AGN2");
        assertUnauthorized("BR-9", "AGN1");
    }

    private void assertUnauthorized(String ref, String agency) {
        assertThatThrownBy(() -> service.load(ref, agency, JOURNEYS, 2, 1))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
    }

    private static SsrRow meal(int journey, int leg) {
        return new SsrRow(5, 1, journey, leg, leg, "ML", 1, 10, "Meal", "EGP");
    }
}
