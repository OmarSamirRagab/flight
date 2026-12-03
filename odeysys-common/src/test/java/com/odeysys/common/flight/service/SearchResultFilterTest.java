package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SearchResultFilterTest {

    private static FlightOffer offer(String total, boolean lcc, String... flightNumbers) {
        LocalDateTime departure = LocalDateTime.of(2027, 1, 10, 8, 0);
        List<FlightOffer.Segment> segments = new java.util.ArrayList<>();
        for (String number : flightNumbers) {
            segments.add(new FlightOffer.Segment("AAA", "BBB", departure, departure.plusHours(1), null, null, 60,
                    "MS", number, "MS", number, null, new FlightOffer.SegmentFare("Y", "K", null)));
            departure = departure.plusHours(2);
        }
        FlightOffer.Journey journey = new FlightOffer.Journey("AAA", "BBB", 0, "Economy", "MS", segments,
                new FlightOffer.JourneyFare(null, null, null, List.of()));
        return new FlightOffer("S", 0, 1, null, List.of(journey), List.of(),
                new FlightOffer.Price(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal(total), "EGP",
                        BigDecimal.ZERO, "EGP", BigDecimal.ONE),
                null, null, false, lcc, new SupplierOfferState("ndc", "X", "EGY", "r", "o", List.of("J")), null);
    }

    @Test
    void gdsDuplicatesKeepCheapestLccAllKeptSortedByPrice() {
        FlightOffer gdsExpensive = offer("300", false, "100");
        FlightOffer gdsCheap = offer("200", false, "100");
        FlightOffer gdsOther = offer("150", false, "200");
        FlightOffer lccA = offer("250", true, "100");
        FlightOffer lccB = offer("250", true, "100");

        List<FlightOffer> result = SearchResultFilter.apply(List.of(gdsExpensive, gdsCheap, gdsOther, lccA, lccB),
                TripType.ONE_WAY);

        assertThat(result).containsExactly(gdsOther, gdsCheap, lccA, lccB);
    }

    @Test
    void dropsFreeOffersAndImpossibleConnections() {
        FlightOffer free = offer("0", true, "1");
        FlightOffer ok = offer("10", true, "1", "2");
        FlightOffer.Journey j = ok.journeys().getFirst();
        FlightOffer.Segment first = j.segments().get(0);
        FlightOffer.Segment second = j.segments().get(1);
        FlightOffer.Segment early = new FlightOffer.Segment(second.origin(), second.destination(),
                first.arrival().minusMinutes(5), second.arrival(), null, null, 60, "MS", "2", "MS", "2", null,
                second.fare());
        FlightOffer broken = new FlightOffer("S", 0, 1, null,
                List.of(new FlightOffer.Journey("AAA", "BBB", 1, "Economy", "MS", List.of(first, early), j.fare())),
                List.of(), ok.price(), null, null, false, true, ok.state(), null);

        assertThat(SearchResultFilter.apply(List.of(free, ok, broken), TripType.ONE_WAY)).containsExactly(ok);
    }
}
