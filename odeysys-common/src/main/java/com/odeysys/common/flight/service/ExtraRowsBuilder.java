package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.HoldBookingRows.ExtraRow;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SelectedExtras.PassengerExtras;
import com.odeysys.common.flight.model.TripType;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The {@code TT_TS_FB_PASSENGER_SSR} rows of the chosen extras (the SSR parts of legacy {@code FlightBookingHelper}).
 * Types: 0 baggage, 1 meal, 2 seat, 3 bundle. An extra belongs to the leg or journey with its origin and destination;
 * one that fits nowhere refuses the booking (legacy left the row out and still charged it). A bundle has a row on every
 * leg of its journey, with the price on the first one.
 */
@Slf4j
final class ExtraRowsBuilder {

    static final int BAGGAGE = 0;
    static final int MEAL = 1;
    static final int SEAT = 2;
    static final int BUNDLE = 3;

    private record Leg(int segmentNo, int legNo, String origin, String destination) {
    }

    private final String bookingRef;
    private final String currency;
    private final List<Leg> legs = new ArrayList<>();
    private final List<FlightOffer.Journey> journeys;
    /** Which leg or journey each supplier flight id was given, so a route flown twice is matched in order. */
    private final Map<String, Object> placed = new LinkedHashMap<>();
    private final List<ExtraRow> rows = new ArrayList<>();
    private int ssrNo = 1;

    private ExtraRowsBuilder(String bookingRef, String currency, List<FlightOffer.Journey> journeys) {
        this.bookingRef = bookingRef;
        this.currency = currency;
        this.journeys = journeys;
        for (int s = 0; s < journeys.size(); s++) {
            List<FlightOffer.Segment> segments = journeys.get(s).segments();
            for (int l = 0; l < segments.size(); l++) {
                legs.add(new Leg(s + 1, l + 1, segments.get(l).origin(), segments.get(l).destination()));
            }
        }
    }

    /** @param journeys the booked journeys, in segment order; @param extras one entry per passenger, in order */
    static List<ExtraRow> build(String bookingRef, String currency, TripType tripType,
                                List<FlightOffer.Journey> journeys, SelectedExtras extras) {
        ExtraRowsBuilder builder = new ExtraRowsBuilder(bookingRef, currency, journeys);
        List<BundleMeta> bundles = extras.bundles();
        int passengerNo = 1;
        for (PassengerExtras passenger : extras.passengers()) {
            if (tripType != TripType.ONE_WAY) {
                // Legacy numbered on over all passengers of a one way only.
                builder.ssrNo = 1;
            }
            builder.passenger(passengerNo++, passenger, bundles);
        }
        return builder.rows;
    }

    private void passenger(int no, PassengerExtras p, List<BundleMeta> bundles) {
        for (BaggageMeta bag : p.baggage()) {
            boolean perSegment = Boolean.TRUE.equals(bag.isBaggagePerSegment());
            Leg leg = perSegment ? leg(bag.flightId(), bag.origin(), bag.destination())
                    : new Leg(journey(bag.flightId(), bag.origin(), bag.destination()), 1, null, null);
            add(no, leg, BAGGAGE, SelectedExtras.amount(bag.amount()), bag.description(), bag.ssrCode());
        }
        for (MealMeta meal : p.meals()) {
            add(no, leg(meal.flightId(), meal.departureAirport(), meal.arrivalAirport()), MEAL,
                    SelectedExtras.amount(meal.mealCharge()), meal.mealDescription(), meal.mealCode());
        }
        for (SelectedSeat seat : p.seats()) {
            String characteristics = seat.cellCharacteristics() == null ? "" : seat.cellCharacteristics().stream()
                    .filter(c -> c != null && !c.isBlank()).collect(Collectors.joining(", "));
            add(no, leg(seat.segmentCode(), seat.segmentOrigin(), seat.segmentDestination()), SEAT,
                    BigDecimal.valueOf(seat.price()), seat.cellAvailability() + " - (" + characteristics + ")",
                    seat.cellCode());
        }
        for (BundleMeta bundle : bundles) {
            int segmentNo = journey(bundle.flightId(), bundle.origin(), bundle.destination());
            String services = bundle.includedServices() == null || bundle.includedServices().isEmpty() ? ""
                    : bundle.includedServices().toString();
            for (Leg leg : legs) {
                if (leg.segmentNo() == segmentNo) {
                    add(no, leg, BUNDLE, leg.legNo() == 1 ? BigDecimal.valueOf(SelectedExtras.price(bundle, p.type()))
                            : BigDecimal.ZERO, services, bundle.bundleCode());
                }
            }
        }
    }

    private void add(int passengerNo, Leg leg, int type, BigDecimal amount, String description, String code) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("FB_BOOKING_REF_NO", bookingRef);
        row.put("PASSENGER_NO", passengerNo);
        row.put("SEGMENT_REF_NO", leg.segmentNo());
        row.put("LEG_NO", leg.legNo());
        row.put("SSR_NO", ssrNo++);
        row.put("SSR_TYPE", type);
        row.put("SSR_AMOUNT", amount);
        row.put("DESCRIPTION", description);
        row.put("BOOKING_STATUS", 0);
        row.put("CURRENCY", currency);
        row.put("UPDATED_SSR_AMOUNT", amount);
        rows.add(new ExtraRow(row, code));
    }

    private Leg leg(String flightId, String origin, String destination) {
        return (Leg) place("leg " + flightId, legs.stream().filter(l -> same(l.origin(), origin)
                && same(l.destination(), destination)).map(Object.class::cast).toList(), origin, destination);
    }

    /** @return the segment number; the only journey of a one way needs no match */
    private int journey(String flightId, String origin, String destination) {
        if (journeys.size() == 1) {
            return 1;
        }
        List<Object> candidates = new ArrayList<>();
        for (int i = 0; i < journeys.size(); i++) {
            FlightOffer.Journey j = journeys.get(i);
            boolean byJourney = same(j.origin(), origin) && same(j.destination(), destination);
            boolean byLegs = same(j.segments().getFirst().origin(), origin)
                    && same(j.segments().getLast().destination(), destination);
            if (byJourney || byLegs) {
                candidates.add(i + 1);
            }
        }
        return (Integer) place("journey " + flightId, candidates, origin, destination);
    }

    private Object place(String key, List<Object> candidates, String origin, String destination) {
        Object known = placed.get(key);
        if (known != null) {
            return known;
        }
        Object place = candidates.stream().filter(c -> !placed.containsValue(c)).findFirst()
                .or(() -> candidates.stream().findFirst()).orElseThrow(() -> {
                    log.warn("[ExtraRowsBuilder][place] {}: no flight {} - {} in the booking", bookingRef, origin,
                            destination);
                    return new LegacyErrorModelException(400, SelectedExtrasService.MSG_INVALID_REQUEST);
                });
        placed.put(key, place);
        return place;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && Objects.equals(a.trim().toUpperCase(), b.trim().toUpperCase());
    }
}
