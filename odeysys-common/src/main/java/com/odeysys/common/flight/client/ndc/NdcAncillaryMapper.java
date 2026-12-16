package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector.Ancillaries;
import com.odeysys.common.flight.client.AncillaryConnector.AncillaryPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.Bag;
import com.odeysys.common.flight.client.AncillaryConnector.MealOffer;
import com.odeysys.common.flight.model.TripType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Baggage and meals of the NDC integration service (port of legacy {@code RetrieveServiceQuotesResponseMapper},
 * {@code BaggageJourneyMapper} and {@code MealSegmentMapper}).
 */
final class NdcAncillaryMapper {

    static final String BAGGAGE = "Baggage";
    static final String MEAL = "Meal";

    private NdcAncillaryMapper() {
    }

    /** The currency of the first priced service; empty when nothing is sold. */
    static Optional<String> currency(NdcAncillaryApi.AncillaryResponse response) {
        return Stream.concat(services(response.segmentsAncillariesDetails()),
                        services(response.journeysAncillariesDetails()))
                .map(NdcAncillaryApi.Ancillary::price).filter(Objects::nonNull).map(NdcSearchApi.Money::currency)
                .filter(c -> c != null && !c.isBlank()).findFirst();
    }

    static Ancillaries map(NdcAncillaryApi.AncillaryResponse response, TripType tripType, double rate) {
        Map<String, NdcSearchApi.Journey> journeys = response.journeys() == null ? Map.of() : response.journeys();
        List<String> journeyIds = new ArrayList<>(journeys.keySet());
        // Multi-city: every journey is onward. Otherwise the first journey is onward and the second the return.
        boolean split = tripType != TripType.MULTI_CITY && journeyIds.size() == 2;
        List<String> onward = split ? journeyIds.subList(0, 1) : journeyIds;
        List<String> inbound = split && tripType == TripType.ROUND_TRIP ? journeyIds.subList(1, 2) : List.of();
        boolean perJourney = services(response.journeysAncillariesDetails())
                .anyMatch(service -> BAGGAGE.equalsIgnoreCase(service.ancillaryCategory()));

        List<AncillaryPassenger> passengers = new ArrayList<>();
        if (response.passengersAncillariesAvailabilty() != null) {
            response.passengersAncillariesAvailabilty().forEach((ref, p) -> passengers.add(new AncillaryPassenger(ref,
                    p.passengerTypeCode(), p.name() == null ? null : p.name().first(),
                    p.name() == null ? null : p.name().middle(), p.name() == null ? null : p.name().last(),
                    bags(response, p, journeys, onward, perJourney, rate),
                    bags(response, p, journeys, inbound, perJourney, rate),
                    meals(response, p, journeys, onward, rate), meals(response, p, journeys, inbound, rate))));
        }
        return new Ancillaries(response.offerId(), response.responseId(), response.isFareCheckRequired(), passengers);
    }

    /** Baggage is sold per journey when the supplier prices any bag there, else per segment. */
    private static List<Bag> bags(NdcAncillaryApi.AncillaryResponse response, NdcAncillaryApi.PassengerAvailability p,
                                  Map<String, NdcSearchApi.Journey> journeys, List<String> journeyIds,
                                  boolean perJourney, double rate) {
        List<Bag> bags = new ArrayList<>();
        if (perJourney) {
            forEachSold(p.journeyAncillariesAvailability(), response.journeysAncillariesDetails(),
                    new HashSet<>(journeyIds), BAGGAGE, (id, service) -> bags.add(bag(id, false,
                            journeys.get(id).origin(), journeys.get(id).destination(), service, rate)));
            return bags;
        }
        forEachSold(p.segmentAncillariesAvailability(), response.segmentsAncillariesDetails(),
                segmentIds(journeys, journeyIds), BAGGAGE, (id, service) -> {
                    NdcSearchApi.Segment segment = segment(response, id);
                    if (segment != null) {
                        bags.add(bag(id, true, segment.origin(), segment.destination(), service, rate));
                    }
                });
        return bags;
    }

    private static Bag bag(String flightId, boolean perSegment, String origin, String destination,
                           NdcAncillaryApi.Ancillary service, double rate) {
        double actual = actual(service);
        return new Bag(flightId, perSegment, origin, destination, service.name(), service.code(),
                service.description(), LegacyAmounts.text(actual * rate), actual, service.availableCount());
    }

    private static List<MealOffer> meals(NdcAncillaryApi.AncillaryResponse response,
                                         NdcAncillaryApi.PassengerAvailability p,
                                         Map<String, NdcSearchApi.Journey> journeys, List<String> journeyIds,
                                         double rate) {
        List<MealOffer> meals = new ArrayList<>();
        forEachSold(p.segmentAncillariesAvailability(), response.segmentsAncillariesDetails(),
                segmentIds(journeys, journeyIds), MEAL, (id, service) -> {
                    NdcSearchApi.Segment s = segment(response, id);
                    if (s == null) {
                        return;
                    }
                    String journeyCode = journeys.values().stream().filter(j -> j.segmentRefIds() != null
                                    && j.segmentRefIds().contains(id)).reduce((first, last) -> last)
                            .map(j -> j.origin() + "/" + j.destination()).orElse(null);
                    double actual = actual(service);
                    meals.add(new MealOffer(id, service.code(), service.name(), service.description(),
                            LegacyAmounts.text(actual * rate), actual, service.availableCount(), s.origin(),
                            s.destination(), s.departureDateTime(), s.arrivalDateTime(), s.departureTerminal(),
                            s.arrivalTerminal() == null || s.arrivalTerminal().isEmpty() ? null : s.arrivalTerminal(),
                            s.operatingFlightNumber(), journeyCode));
                });
        return meals;
    }

    private interface Sold {
        void accept(String flightId, NdcAncillaryApi.Ancillary service);
    }

    /** The priced services of the category the passenger may buy, per journey or segment of the given ids. */
    private static void forEachSold(Map<String, List<String>> availability,
                                    Map<String, List<NdcAncillaryApi.Ancillary>> details, Set<String> flightIds,
                                    String category, Sold action) {
        if (availability == null || details == null) {
            return;
        }
        availability.forEach((flightId, codes) -> {
            List<NdcAncillaryApi.Ancillary> services = details.get(flightId);
            if (!flightIds.contains(flightId) || codes == null || services == null) {
                return;
            }
            services.stream().filter(s -> s != null && s.price() != null && codes.contains(s.code())
                    && category.equalsIgnoreCase(s.ancillaryCategory())).forEach(s -> action.accept(flightId, s));
        });
    }

    private static Set<String> segmentIds(Map<String, NdcSearchApi.Journey> journeys, List<String> journeyIds) {
        Set<String> ids = new HashSet<>();
        journeyIds.stream().map(journeys::get).filter(j -> j != null && j.segmentRefIds() != null)
                .forEach(j -> ids.addAll(j.segmentRefIds()));
        return ids;
    }

    private static NdcSearchApi.Segment segment(NdcAncillaryApi.AncillaryResponse response, String id) {
        return response.flightSegments() == null ? null : response.flightSegments().get(id);
    }

    private static double actual(NdcAncillaryApi.Ancillary service) {
        return service.price().amount() == null ? 0 : service.price().amount().doubleValue();
    }

    private static Stream<NdcAncillaryApi.Ancillary> services(Map<String, List<NdcAncillaryApi.Ancillary>> details) {
        return details == null ? Stream.empty() : details.values().stream().filter(Objects::nonNull)
                .flatMap(List::stream).filter(Objects::nonNull);
    }
}
