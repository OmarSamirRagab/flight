package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlightTokenStoreTest {

    private static final Duration TTL = Duration.ofMinutes(20);

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private FlightTokenStore store;

    static ConfirmedFlight flight(String agencyCode, int userId) {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "JED", dep, dep.plusHours(2), null, null, 120,
                "VF", "1", "VF", "1", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer.Journey journey = new FlightOffer.Journey("CAI", "JED", 0, "Economy", "VF", List.of(segment),
                new FlightOffer.JourneyFare(null, null, null, List.of()));
        FlightOffer offer = new FlightOffer("AJet", 0, 42, null, List.of(journey),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, BigDecimal.TEN, BigDecimal.ONE)),
                new FlightOffer.Price(BigDecimal.TEN, BigDecimal.ONE, new BigDecimal("11"), "EGP", BigDecimal.ONE,
                        "USD", BigDecimal.ONE), null, null, false, true,
                new SupplierOfferState("ndc", "AJet", "EGY", "resp", "OFF", List.of("J")),
                new FlightOffer.Pricing(Map.of(PaxType.ADT, new FlightOffer.PaxCharges(BigDecimal.ONE, BigDecimal.ZERO,
                        BigDecimal.ZERO)), BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("12"),
                        BigDecimal.ZERO, null));
        FlightSearchQuery query = new FlightSearchQuery(TripType.ONE_WAY, List.of(
                new FlightSearchQuery.Leg("CAI", "JED", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
        return new ConfirmedFlight(userId, agencyCode, TripType.ONE_WAY, true, "resp", new BigDecimal("5"), query,
                offer, "fc", "OFF2", new ConfirmedOfferFlags(true, false, true, "DC", false, null, false, false, false,
                false, true, false), false, Instant.parse("2026-12-03T10:00:00Z"));
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        store = new FlightTokenStore(redis, JsonMapper.builder().build(), TTL);
    }

    private String saved(ConfirmedFlight flight) {
        store.save("tok", flight);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(values).set(eq("flight:token:tok"), json.capture(), eq(TTL));
        when(values.get("flight:token:tok")).thenReturn(json.getValue());
        return json.getValue();
    }

    @Test
    void savesWithTheOfferLifetimeAndReadsBackForTheOwner() {
        ConfirmedFlight flight = flight("AGN1", 5);
        saved(flight);
        assertThat(store.find("tok", "AGN1", 5)).contains(flight);
    }

    @Test
    void anotherUserOrAgencyGetsNothing() {
        saved(flight("AGN1", 5));
        assertThat(store.find("tok", "AGN1", 6)).isEmpty();
        assertThat(store.find("tok", "AGN2", 5)).isEmpty();
        assertThat(store.find("", "AGN1", 5)).isEmpty();
        assertThat(store.find("other", "AGN1", 5)).isEmpty();
    }

    @Test
    void deletesOnlyTheOwnersToken() {
        saved(flight("AGN1", 5));
        when(redis.delete("flight:token:tok")).thenReturn(true);

        assertThat(store.delete("tok", "AGN2", 5)).isFalse();
        verify(redis, never()).delete(anyString());

        assertThat(store.delete("tok", "AGN1", 5)).isTrue();
        verify(redis).delete("flight:token:tok");
    }

    @Test
    void updateKeepsTheRemainingLifetimeAndOnlyForTheOwner() {
        ConfirmedFlight flight = flight("AGN1", 5);
        saved(flight);
        when(redis.getExpire("flight:token:tok", java.util.concurrent.TimeUnit.MILLISECONDS)).thenReturn(65_000L);
        when(values.setIfPresent(eq("flight:token:tok"), anyString(), eq(Duration.ofMillis(65_000L)))).thenReturn(true);

        ConfirmedFlight updated = flight.withCurrentIdentity("OFF-P", "resp-P");
        assertThat(store.update("tok", updated, "AGN1", 5)).isTrue();
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(values).setIfPresent(eq("flight:token:tok"), json.capture(), eq(Duration.ofMillis(65_000L)));
        when(values.get("flight:token:tok")).thenReturn(json.getValue());
        ConfirmedFlight read = store.find("tok", "AGN1", 5).orElseThrow();
        assertThat(read.currentOfferId()).isEqualTo("OFF-P");
        assertThat(read.currentResponseIdOrConfirmed()).isEqualTo("resp-P");
        assertThat(read.confirmedOfferId()).isEqualTo(flight.confirmedOfferId());

        assertThat(store.update("tok", updated, "AGN1", 6)).isFalse();
        when(redis.getExpire("flight:token:tok", java.util.concurrent.TimeUnit.MILLISECONDS)).thenReturn(-2L);
        assertThat(store.update("tok", updated, "AGN1", 5)).isFalse();
    }

    @Test
    void aFlightStoredBeforeThePassengerStepReadsWithoutCurrentIds() {
        ConfirmedFlight flight = flight("AGN1", 5);
        String json = saved(flight).replace(",\"currentOfferId\":null,\"currentResponseId\":null", "");
        when(values.get("flight:token:tok")).thenReturn(json);
        ConfirmedFlight read = store.find("tok", "AGN1", 5).orElseThrow();
        assertThat(read.currentOfferId()).isNull();
        assertThat(read.currentResponseIdOrConfirmed()).isEqualTo(flight.fareConfirmResponseId());
    }
}
