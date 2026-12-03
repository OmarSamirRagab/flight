package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SponsoredFlightRule;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SponsoredFlightRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SponsoredFlightServiceTest {

    private static final LocalDateTime DEP = LocalDateTime.of(2027, 1, 10, 22, 0);

    private static FlightOffer.Segment segment(String from, String to, LocalDateTime departure, String carrier,
                                               String flight) {
        return new FlightOffer.Segment(from, to, departure, departure.plusHours(3), null, null, 180, carrier, flight,
                carrier, flight, null, new FlightOffer.SegmentFare("Y", "K", "Y"));
    }

    private static FlightOffer offer(int credentialId, FlightOffer.Segment... segments) {
        FlightOffer.Journey journey = new FlightOffer.Journey(segments[0].origin(),
                segments[segments.length - 1].destination(), segments.length - 1, "Economy", "MS", List.of(segments),
                new FlightOffer.JourneyFare(null, null, null, List.of()));
        return new FlightOffer("EgyptAirEgy", 0, credentialId, null, List.of(journey), List.of(),
                new FlightOffer.Price(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, "EGP", BigDecimal.ONE, "EGP",
                        BigDecimal.ONE), null, null, false, false, null, null);
    }

    private static SponsoredFlightRule rule(String key, String airline, String flightNo, String from, String to) {
        return new SponsoredFlightRule(key, airline, flightNo, from, to);
    }

    @Test
    void routeKeyIsCredentialThenEverySegment() {
        assertThat(SponsoredFlightService.routeKey(offer(42, segment("CAI", "JED", DEP, "MS", "1"),
                segment("JED", "DXB", DEP.plusHours(5), "MS", "2")))).isEqualTo("42,CAI-JED,JED-DXB");
    }

    @Test
    void ruleNeedsDatesCarrierAndOptionalFlightNumber() {
        FlightOffer overnight = offer(42, segment("CAI", "DXB", DEP, "MS", "910")); // arrives on the 11th
        assertThat(SponsoredFlightService.matches(rule("k", "ms", null, "2027-01-10", "2027-01-11"), overnight)).isTrue();
        assertThat(SponsoredFlightService.matches(rule("k", "MS", "", "2027-01-10", "2027-01-10"), overnight)).isFalse();
        assertThat(SponsoredFlightService.matches(rule("k", "SV", null, "2027-01-01", "2027-02-01"), overnight)).isFalse();
        assertThat(SponsoredFlightService.matches(rule("k", "MS", "910", "2027-01-01", "2027-02-01"), overnight)).isTrue();
        assertThat(SponsoredFlightService.matches(rule("k", "MS", "911", "2027-01-01", "2027-02-01"), overnight)).isFalse();
    }

    @Test
    void onlyTheFirstMatchingOfferInResultOrderIsSponsored() {
        SponsoredFlightRepository repository = mock(SponsoredFlightRepository.class);
        when(repository.activeRules(5, 1)).thenReturn(List.of(
                rule(" 42 , cai-dxb ", "MS", null, "2027-01-01", "2027-12-31")));
        Map<String, FlightOffer> offers = new LinkedHashMap<>();
        offers.put("a", offer(41, segment("CAI", "DXB", DEP, "MS", "910")));
        offers.put("b", offer(42, segment("CAI", "DXB", DEP, "MS", "910")));
        offers.put("c", offer(42, segment("CAI", "DXB", DEP, "MS", "912")));

        assertThat(new SponsoredFlightService(repository).sponsoredOfferId("5", TripType.ONE_WAY, offers))
                .isEqualTo("b");
        verify(repository).activeRules(5, 1);
        assertThat(new SponsoredFlightService(repository).sponsoredOfferId(null, TripType.ONE_WAY, offers)).isNull();
    }
}
