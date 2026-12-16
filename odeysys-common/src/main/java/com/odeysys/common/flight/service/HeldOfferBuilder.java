package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.HeldBookingRepository.Book;
import com.odeysys.common.flight.repository.HeldBookingRepository.Leg;
import com.odeysys.common.flight.repository.HeldBookingRepository.Passenger;
import com.odeysys.common.flight.repository.HeldBookingRepository.Segment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The offer and search of a held booking rebuilt from its rows (legacy {@code MyBookingService.getFlightBookingBean}),
 * so that the pricing stage can price it again: the supplier fare as stored (agency currency), the prices the booking
 * was saved with in {@link FlightOffer#pricing()}.
 */
final class HeldOfferBuilder {

    private static final DateTimeFormatter DAY_FIRST = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*h\\s*(\\d+)\\s*m");

    private HeldOfferBuilder() {
    }

    record Held(TripType tripType, FlightSearchQuery query, FlightOffer offer) {
    }

    static Held build(Book book, List<Segment> segments, List<Leg> legs, List<Passenger> passengers,
                      SupplierOfferState state) {
        TripType tripType = switch (book.tripType()) {
            case 2 -> TripType.ROUND_TRIP;
            case 3 -> TripType.MULTI_CITY;
            default -> TripType.ONE_WAY;
        };
        int adults = (int) passengers.stream().filter(p -> p.type() == 0).count();
        int children = (int) passengers.stream().filter(p -> p.type() == 1).count();
        int infants = (int) passengers.stream().filter(p -> p.type() == 2).count();

        List<FlightOffer.Journey> journeys = new ArrayList<>();
        List<FlightSearchQuery.Leg> queryLegs = new ArrayList<>();
        for (Segment segment : segments) {
            List<FlightOffer.Segment> flights = legs.stream().filter(l -> l.segmentNo() == segment.no())
                    .map(l -> flight(l, segment)).toList();
            if (flights.isEmpty()) {
                throw new IllegalStateException("Booking " + book.bookingRef() + " segment " + segment.no()
                        + " has no flight");
            }
            String cabin = cabinName(segment.cabinClass());
            journeys.add(new FlightOffer.Journey(segment.origin(), segment.destination(), flights.size() - 1, cabin,
                    segment.platingCarrier(), flights, new FlightOffer.JourneyFare(null, book.fareType(), null,
                    List.of())));
            LocalDate date = segment.travelDate() != null ? segment.travelDate().toLocalDate()
                    : flights.getFirst().departure().toLocalDate();
            queryLegs.add(new FlightSearchQuery.Leg(segment.origin(), segment.destination(), date, cabin, List.of()));
        }
        if (journeys.isEmpty()) {
            throw new IllegalStateException("Booking " + book.bookingRef() + " has no segment");
        }
        Segment first = segments.getFirst();
        List<FlightOffer.PaxFare> paxFares = new ArrayList<>();
        addFare(paxFares, PaxType.ADT, adults, first.adultBase(), first.adultTax());
        addFare(paxFares, PaxType.CHD, children, first.childBase(), first.childTax());
        addFare(paxFares, PaxType.INF, infants, first.infantBase(), first.infantTax());
        FlightOffer.Price price = new FlightOffer.Price(book.base(), book.taxes(), book.total(), book.currency(),
                book.supplierTotal(), book.supplierCurrency(), book.rate());
        FlightOffer.Pricing stored = new FlightOffer.Pricing(Map.of(), book.markup(), book.discount(),
                book.serviceCharge(), book.odeysysFare().add(book.discount()), book.agencyMarkup(), null);
        FlightOffer offer = new FlightOffer(book.supplierName(), null, credentialId(book), null, journeys, paxFares,
                price, null, null, book.multiCarrier(), first.vendorType() != 1, state, stored);
        return new Held(tripType, new FlightSearchQuery(tripType, queryLegs, adults, children, infants,
                book.baggageFareOnly()), offer);
    }

    /** The ticketing credential, the search one when none was recorded. */
    static int credentialId(Book book) {
        return book.ticketingPccId() != 0 ? book.ticketingPccId() : book.searchPccId();
    }

    private static void addFare(List<FlightOffer.PaxFare> fares, PaxType type, int count, BigDecimal base,
                                BigDecimal tax) {
        if (count > 0) {
            fares.add(new FlightOffer.PaxFare(type, count, base, tax));
        }
    }

    private static FlightOffer.Segment flight(Leg leg, Segment segment) {
        LocalDateTime departure = at(leg.departureDate(), leg.departureTime(), segment.travelDate());
        LocalDateTime arrival = at(leg.arrivalDate(), leg.arrivalTime(), departure);
        return new FlightOffer.Segment(leg.origin(), leg.destination(), departure, arrival, leg.departureTerminal(),
                leg.arrivalTerminal(), minutes(leg.duration()), leg.airline(), leg.flightNo(), leg.airline(),
                leg.flightNo(), leg.equipment(), new FlightOffer.SegmentFare(leg.cabinClass(),
                leg.bookingClass() == null ? "" : leg.bookingClass().trim(), null));
    }

    static LocalDateTime at(String date, String time, LocalDateTime fallback) {
        LocalDate day = date(date);
        if (day == null) {
            if (fallback == null) {
                throw new IllegalStateException("A flight has no date");
            }
            return fallback;
        }
        try {
            return day.atTime(time == null || time.isBlank() ? LocalTime.MIDNIGHT : LocalTime.parse(time.trim()));
        } catch (DateTimeParseException e) {
            return day.atStartOfDay();
        }
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(text, DAY_FIRST);
            } catch (DateTimeParseException again) {
                return null;
            }
        }
    }

    static int minutes(String duration) {
        Matcher m = duration == null ? null : DURATION.matcher(duration);
        return m != null && m.find() ? Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2)) : 0;
    }

    /** Inverse of {@link HoldBookingRowsBuilder#cabinType}. */
    static String cabinName(int cabin) {
        return switch (cabin) {
            case 2 -> "Premium Economy";
            case 3 -> "Business";
            case 4 -> "First";
            default -> "Economy";
        };
    }
}
