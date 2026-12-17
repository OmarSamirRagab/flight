package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.dto.ReissueSearchRequest.Route;
import com.odeysys.common.reissue.model.ReissueBooking;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Legacy {@code ReissueSearchValidator} and {@code ReissueShopRequestMapper}: malformed or past dates and bad airports
 * are a 400, selection rules a 422, each with its own message; then the routes as reshop legs.
 */
public final class ReissueSearchValidator {

    private static final DateTimeFormatter CONTRACT_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter WIRE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    /** core-services' own limit on changed journeys. */
    private static final int MAX_CHANGED_JOURNEYS = 6;

    private ReissueSearchValidator() {
    }

    public static void validate(ReissueSearchRequest request, ReissueBooking booking, boolean allJourneysRequired,
                                boolean allPassengersRequired) {
        List<Route> routes = request == null || request.routes() == null ? List.of() : request.routes();
        if (routes.isEmpty()) {
            throw new ValidationException(ReissueMessages.NO_ROUTE_ENTRY);
        }
        if (routes.size() > MAX_CHANGED_JOURNEYS) {
            throw new ValidationException(String.format(ReissueMessages.TOO_MANY_CHANGED_JOURNEYS_FORMAT,
                    MAX_CHANGED_JOURNEYS, routes.size()));
        }
        Set<Integer> bookingJourneys = booking.journeySequences();
        Set<Integer> routed = new HashSet<>();
        for (Route route : routes) {
            int sequence = route == null ? 0 : route.journeySequence();
            if (sequence < 1) {
                throw new ValidationException(String.format(ReissueMessages.INVALID_JOURNEY_SEQUENCE_FORMAT, sequence));
            }
            if (!bookingJourneys.contains(sequence)) {
                throw new ValidationException(String.format(ReissueMessages.UNKNOWN_JOURNEY_SEQUENCE_FORMAT, sequence));
            }
            if (!routed.add(sequence)) {
                throw new ValidationException(String.format(ReissueMessages.DUPLICATE_JOURNEY_SEQUENCE_FORMAT,
                        sequence));
            }
            validateDate(route);
            airport(route.origin(), "routes[].origin", String.format(ReissueMessages.ORIGIN_REQUIRED_FORMAT, sequence));
            airport(route.destination(), "routes[].destination",
                    String.format(ReissueMessages.DESTINATION_REQUIRED_FORMAT, sequence));
            String origin = route.origin().trim();
            if (origin.equalsIgnoreCase(route.destination().trim())) {
                throw new ValidationException(String.format(ReissueMessages.SAME_ORIGIN_AND_DESTINATION_FORMAT,
                        sequence, origin));
            }
        }
        if (allJourneysRequired && !routed.containsAll(bookingJourneys)) {
            throw new ValidationException(ReissueMessages.ALL_JOURNEYS_REQUIRED);
        }
        datesInOrder(routes, booking);
        List<Integer> selected = request.passengerSequences() == null ? List.of() : request.passengerSequences();
        Set<Integer> bookingPassengers = booking.passengerSequences();
        for (Integer sequence : selected) {
            if (sequence == null || !bookingPassengers.contains(sequence)) {
                throw new ValidationException(String.format(ReissueMessages.UNKNOWN_PASSENGER_SEQUENCE_FORMAT,
                        sequence));
            }
        }
        if (allPassengersRequired && !new HashSet<>(selected).containsAll(bookingPassengers)) {
            throw new ValidationException(ReissueMessages.ALL_PASSENGERS_REQUIRED);
        }
    }

    private static void validateDate(Route route) {
        String value = route.dateOfJourney();
        if (value == null || value.isBlank()) {
            throw new BadRequestException(String.format(ReissueMessages.INVALID_DATE_FORMAT_FORMAT,
                    route.journeySequence()));
        }
        LocalDate date;
        try {
            date = LocalDate.parse(value, CONTRACT_DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(String.format(ReissueMessages.INVALID_DATE_FORMAT_FORMAT,
                    route.journeySequence()));
        }
        if (date.isBefore(LocalDate.now())) {
            throw new BadRequestException(String.format(ReissueMessages.DATE_IN_THE_PAST_FORMAT,
                    route.journeySequence()));
        }
    }

    private static void airport(String airport, String field, String missing) {
        if (airport == null || airport.isBlank()) {
            BadRequestException e = new BadRequestException(missing);
            e.addDetails(List.of(ErrorDetail.of(field, null, "is required")));
            throw e;
        }
        String code = airport.trim();
        if (code.length() != 3 || !code.equals(code.toUpperCase(Locale.ROOT))) {
            BadRequestException e = new BadRequestException("'" + code + "' is not a valid airport code");
            e.addDetails(List.of(ErrorDetail.of(field, null, "must be a 3-letter IATA airport code")));
            throw e;
        }
    }

    /** Journey n may not depart before journey n-1; a kept journey counts with its booked date. */
    private static void datesInOrder(List<Route> routes, ReissueBooking booking) {
        Map<Integer, Route> routed = new HashMap<>();
        routes.forEach(r -> routed.put(r.journeySequence(), r));
        Map<Integer, List<LegRow>> legs = booking.legsByJourney();
        Integer previousSequence = null;
        LocalDate previousDate = null;
        for (Integer sequence : booking.journeySequences()) {
            Route route = routed.get(sequence);
            LocalDate date = route != null ? LocalDate.parse(route.dateOfJourney().trim(), CONTRACT_DATE)
                    : ReissueBooking.firstLegDate(legs.get(sequence)).orElse(null);
            if (date == null) {
                continue;
            }
            if (previousDate != null && date.isBefore(previousDate)) {
                throw new ValidationException(String.format(ReissueMessages.DATES_OUT_OF_ORDER_FORMAT, sequence,
                        previousSequence));
            }
            previousSequence = sequence;
            previousDate = date;
        }
    }

    /** Legacy {@code mapRoutesIntoLegs}: the changed journeys only, by their 1-based position, sorted. */
    public static List<com.odeysys.common.reissue.client.ReissueWire.SearchCriteria> legs(
            ReissueSearchRequest request, ReissueBooking booking) {
        Map<Integer, Integer> ordinals = new LinkedHashMap<>();
        int position = 1;
        for (Integer sequence : booking.journeySequences()) {
            ordinals.put(sequence, position++);
        }
        List<com.odeysys.common.reissue.client.ReissueWire.SearchCriteria> legs = new ArrayList<>();
        for (Route route : request.routes()) {
            if (route != null) {
                legs.add(new com.odeysys.common.reissue.client.ReissueWire.SearchCriteria(code(route.origin()),
                        code(route.destination()), wireDate(route.dateOfJourney()), route.cabinClass(),
                        ordinals.get(route.journeySequence())));
            }
        }
        legs.sort(java.util.Comparator.comparingInt(l -> l.journeySeq() == null ? Integer.MAX_VALUE : l.journeySeq()));
        return legs;
    }

    private static String code(String airport) {
        return airport == null || airport.isBlank() ? null : airport.trim().toUpperCase(Locale.ROOT);
    }

    private static String wireDate(String date) {
        try {
            return date == null ? null : LocalDate.parse(date.trim(), CONTRACT_DATE).format(WIRE_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
