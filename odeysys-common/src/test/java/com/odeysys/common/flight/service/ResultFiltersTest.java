package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResultFiltersTest {

    private static FlightOffer offer(String cabin, String checkIn) {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusHours(2), null, null, 120,
                "MS", "1", "MS", "1", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer.Journey journey = new FlightOffer.Journey("CAI", "JED", 0, cabin, "MS", List.of(segment),
                new FlightOffer.JourneyFare(null, null, null, List.of(new FlightOffer.Baggage(PaxType.ADT, checkIn, null))));
        return new FlightOffer("S", 0, 1, null, List.of(journey), List.of(),
                new FlightOffer.Price(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, "EGP", BigDecimal.ONE, "EGP",
                        BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "X", "EGY", "r", "o", List.of("J")), null);
    }

    private static FlightSearchQuery query(String cabinCode) {
        return new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "JED",
                LocalDate.of(2027, 1, 10), cabinCode, List.of())), 1, 0, 0);
    }

    @Test
    void cabinFilterMatchesLegacyKeywords() {
        FlightOffer economy = offer("Economy", "1PC");
        FlightOffer premium = offer("Premium Economy", "1PC");
        FlightOffer business = offer("Business", "1PC");
        FlightOffer unknown = offer("", "1PC"); // no cabin: "" is "contained" in every keyword, also "premium"

        assertThat(ResultFilters.cabin(List.of(economy, premium, business, unknown), query("1"))).containsExactly(economy);
        assertThat(ResultFilters.cabin(List.of(economy, premium, business), query("2"))).containsExactly(premium);
        assertThat(ResultFilters.cabin(List.of(economy, premium, business, unknown), query("3")))
                .containsExactly(business, unknown);
        assertThat(ResultFilters.cabin(List.of(economy, premium), query("9"))).containsExactly(economy, premium);
    }

    @Test
    void baggageOnlyDropsOffersWithoutCheckedBaggage() {
        FlightOffer bag = offer("Economy", "2PC");
        FlightOffer none = offer("Economy", "");
        FlightOffer zero = offer("Economy", "Number 0 Piece Allowed");
        assertThat(ResultFilters.baggageOnly(List.of(bag, none, zero), TripType.ONE_WAY)).containsExactly(bag);
    }
}
