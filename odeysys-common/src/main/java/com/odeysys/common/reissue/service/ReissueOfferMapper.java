package com.odeysys.common.reissue.service;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.dto.ReissueGraph.Airport;
import com.odeysys.common.reissue.dto.ReissueGraph.Baggage;
import com.odeysys.common.reissue.dto.ReissueGraph.Carrier;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Journey;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.PassengerFare;
import com.odeysys.common.reissue.dto.ReissueGraph.PaxPricing;
import com.odeysys.common.reissue.dto.ReissueGraph.PriceClass;
import com.odeysys.common.reissue.dto.ReissueGraph.PriceDetails;
import com.odeysys.common.reissue.dto.ReissueGraph.Pricing;
import com.odeysys.common.reissue.dto.ReissueGraph.Properties;
import com.odeysys.common.reissue.dto.ReissueGraph.Segment;
import com.odeysys.common.reissue.dto.ReissueGraph.SegmentDetails;
import com.odeysys.common.reissue.dto.ReissueGraph.SupplierPrices;
import com.odeysys.common.reissue.dto.ReissueGraph.Tax;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * core-services' reissue graph into {@link Graph}: legacy {@code ReissueResponseMapper} and its mappers (money into
 * the agency currency, per-passenger figures times the passenger count), {@code ReissueOfferGraphMapper.mapGraph} /
 * {@code mapRepriceGraph} and {@code FlightReferenceNamesPopulator}.
 */
@Component
@RequiredArgsConstructor
public class ReissueOfferMapper {

    private static final List<String> PAX_ORDER = List.of("ADT", "CHD", "INF");
    private static final Set<String> PAX_TYPES = Set.of("ADT", "CHD", "CNN", "INF", "A", "C", "IN");

    private final ExchangeRateService exchangeRates;
    private final ReissueRepository repository;
    private final PricingDataRepository pricingData;

    /** The answer could not be mapped (no rate, no passenger count): legacy failed the call with its generic error. */
    public static class Unmappable extends RuntimeException {
        Unmappable(String message) {
            super(message);
        }
    }

    /** A figure in both currencies (legacy {@code CoreServiceMoneyBean}). */
    record Converted(BigDecimal amount, String currency, BigDecimal supplierAmount, String supplierCurrency,
                     Double rate) {
        Money agency() {
            return new Money(amount, currency);
        }

        Money supplier() {
            return new Money(supplierAmount, supplierCurrency);
        }
    }

    /** Legacy {@code CoreServicesMoneyConverter}: one per answer, one rate lookup per currency. */
    final class Converter {
        private final String target;
        private final Map<String, Double> rates = new HashMap<>();

        Converter(String target) {
            this.target = target == null || target.isBlank() ? null : target.trim();
        }

        Converted convert(ReissueWire.Money money, Integer quantity) {
            if (money == null) {
                return null;
            }
            String currency = money.currency() == null || money.currency().isBlank() ? null : money.currency().trim();
            if (money.amount() == null && currency == null) {
                return null;
            }
            if (money.amount() == null) {
                return new Converted(null, target, null, currency, null);
            }
            BigDecimal party = quantity == null || quantity <= 1 ? money.amount()
                    : money.amount().multiply(BigDecimal.valueOf(quantity.longValue()));
            double rate = rate(currency);
            return new Converted(rate == 1.0d ? party : party.multiply(BigDecimal.valueOf(rate)), target, party,
                    currency, rate);
        }

        private double rate(String currency) {
            if (target == null) {
                throw new Unmappable("the agency has no currency, a figure in " + currency + " cannot be converted");
            }
            if (currency == null) {
                throw new Unmappable("core-services stated an amount with no currency");
            }
            if (currency.equalsIgnoreCase(target)) {
                return 1.0d;
            }
            // Every auto-reissue supplier uses the global rate (legacy ExchangeRateType.GLOBAL).
            return rates.computeIfAbsent(currency.toUpperCase(Locale.ROOT), c -> exchangeRates.rate(c, target, null)
                    .map(BigDecimal::doubleValue)
                    .orElseThrow(() -> new Unmappable("no exchange rate from " + c + " to " + target)));
        }
    }

    // ---------------------------------------------------------------- graphs

    public Graph reshop(ReissueWire.ReshopResponse wire, ReissueBooking booking, SupplierAccount account,
                        String agencyCurrency) {
        if (wire == null) {
            return new Graph(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(),
                    new LinkedHashMap<>(), new LinkedHashMap<>(), tripType(booking));
        }
        Converter converter = new Converter(agencyCurrency);
        Map<String, Offer> offers = new LinkedHashMap<>();
        if (wire.offers() != null) {
            for (ReissueWire.Offer offer : wire.offers()) {
                if (offer != null && offer.offerId() != null && !offer.offerId().isBlank()) {
                    offers.put(offer.offerId(), offer(offer, converter, account, wire.responseId()));
                }
            }
        }
        return graph(wire.flightSegments(), wire.journeys(), wire.priceClasses(), wire.baggageDetails(), offers,
                booking);
    }

    public Graph reprice(ReissueWire.RepriceResponse wire, ReissueBooking booking, SupplierAccount account,
                         String agencyCurrency) {
        if (wire == null) {
            return new Graph(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(),
                    new LinkedHashMap<>(), new LinkedHashMap<>(), tripType(booking));
        }
        Map<String, Offer> offers = new LinkedHashMap<>();
        ReissueWire.Offer selected = wire.selectedOffer();
        if (selected != null && selected.offerId() != null && !selected.offerId().isBlank()) {
            offers.put(selected.offerId(), offer(selected, new Converter(agencyCurrency), account,
                    wire.responseId()));
        }
        return graph(wire.flightSegments(), wire.journeys(), wire.priceClasses(), wire.baggageDetails(), offers,
                booking);
    }

    private Graph graph(Map<String, ReissueWire.FlightSegment> wireSegments,
                        Map<String, ReissueWire.Journey> wireJourneys, Map<String, ReissueWire.PriceClass> wireClasses,
                        Map<String, ReissueWire.Baggage> wireBaggage, Map<String, Offer> offers,
                        ReissueBooking booking) {
        Map<String, Segment> segments = new LinkedHashMap<>();
        if (wireSegments != null) {
            wireSegments.forEach((id, s) -> {
                if (s != null) {
                    segments.put(id, segment(s));
                }
            });
        }
        Map<String, Journey> journeys = new LinkedHashMap<>();
        if (wireJourneys != null) {
            wireJourneys.forEach((id, j) -> {
                if (j != null) {
                    journeys.put(id, new Journey(j.origin(), j.destination(), j.numberOfStops(),
                            j.segmentRefIds() == null ? List.of() : List.copyOf(j.segmentRefIds()), null));
                }
            });
        }
        Map<String, PriceClass> classes = new LinkedHashMap<>();
        if (wireClasses != null) {
            wireClasses.forEach((id, c) -> {
                if (c != null) {
                    classes.put(id, new PriceClass(c.priceClassName(), c.fareDescription(), null,
                            c.rulesAndPenalties() == null ? new ArrayList<>() : new ArrayList<>(c.rulesAndPenalties())));
                }
            });
        }
        Map<String, Baggage> baggage = new LinkedHashMap<>();
        if (wireBaggage != null) {
            wireBaggage.forEach((id, b) -> {
                if (b != null) {
                    baggage.put(id, new Baggage(b.carryOnBaggage(), b.checkInBaggage()));
                }
            });
        }
        Graph graph = new Graph(nameSegments(segments), journeys, classes, baggage, offers, null);
        graph = graph.withTripType(tripType(booking, graph));
        return withJourneyCabins(graph);
    }

    private Offer offer(ReissueWire.Offer wire, Converter converter, SupplierAccount account, String responseId) {
        List<ConvertedFare> fares = fares(wire.passengerFareBreakdown(), converter);
        ConvertedPrice price = price(wire.priceDetails(), converter);
        ConvertedChange change = change(wire.modifyPrice(), converter);

        List<PassengerFare> supplierFares = fares.stream().map(f -> f.view(Converted::supplier, null)).toList();
        SupplierPrices supplierPrices = price == null && change == null && supplierFares.isEmpty() ? null
                : new SupplierPrices(change == null ? null : change.singleRate(),
                price == null ? null : price.view(Converted::supplier), supplierFares,
                change == null ? null : change.view(Converted::supplier, true));
        Metadata metadata = new Metadata(responseId, wire.offerId(), wire.repriceRequired(),
                wire.fareConfirmRequired(), supplierPrices, null, 0, null, Metadata.TYPE);
        Properties properties = new Properties(account.supplierName(),
                account.credential("display_name").or(() -> account.credential("displayname")).orElse(null), false,
                null, null, null, false, account.credentialName());
        return new Offer(wire.offerJourneys() == null ? List.of() : List.copyOf(wire.offerJourneys()),
                fares.stream().map(f -> f.view(Converted::agency, f.segmentDetails())).toList(),
                price == null ? null : price.view(Converted::agency), properties, metadata,
                change == null ? null : change.view(Converted::agency, false));
    }

    // ---------------------------------------------------------------- money blocks

    private record ConvertedFare(String typeCode, int quantity, Converted tax, Converted base,
                                 List<SegmentDetails> segmentDetails) {
        PassengerFare view(Function<Converted, Money> side, List<SegmentDetails> details) {
            return new PassengerFare(typeCode, quantity, of(tax, side), of(base, side), of(base, side),
                    zero(base, side), zero(base, side), details);
        }
    }

    private record ConvertedPrice(Converted total, Converted tax, Converted base) {
        PriceDetails view(Function<Converted, Money> side) {
            return new PriceDetails(of(tax, side), of(base, side), zero(total, side), zero(total, side),
                    of(total, side), of(total, side), of(total, side), of(total, side), of(total, side));
        }
    }

    private record ConvertedPax(String typeCode, int quantity, Converted base, Converted tax, Converted penalty,
                                List<ConvertedTax> taxes) {}

    private record ConvertedTax(String code, Converted amount) {}

    private record ConvertedChange(Converted base, Converted tax, Converted penalty, Converted total,
                                   List<ConvertedPax> rows) {
        /** Legacy {@code ReissueModifyPriceBean.singleRate}: null when the block's figures disagree. */
        Double singleRate() {
            Double agreed = null;
            for (Converted figure : java.util.Arrays.asList(total, base, tax, penalty)) {
                if (figure == null || figure.rate() == null) {
                    continue;
                }
                if (agreed == null) {
                    agreed = figure.rate();
                } else if (agreed.compareTo(figure.rate()) != 0) {
                    return null;
                }
            }
            return agreed;
        }

        Pricing view(Function<Converted, Money> side, boolean withTotal) {
            List<PaxPricing> paxRows = rows.stream().map(r -> new PaxPricing(r.typeCode(), r.quantity(),
                    of(r.base(), side), of(r.tax(), side), of(r.penalty(), side), null, null,
                    r.taxes().stream().map(t -> new Tax(t.code(), of(t.amount(), side))).toList())).toList();
            return new Pricing(of(base, side), of(tax, side), of(penalty, side), null, null,
                    withTotal ? of(total, side) : null, paxRows);
        }
    }

    private static Money of(Converted value, Function<Converted, Money> side) {
        return value == null ? null : side.apply(value);
    }

    /** Legacy {@code ofCurrency}: zero in the figure's currency. */
    private static Money zero(Converted value, Function<Converted, Money> side) {
        return value == null ? null : side.apply(new Converted(BigDecimal.ZERO, value.currency(), BigDecimal.ZERO,
                value.supplierCurrency(), value.rate()));
    }

    private List<ConvertedFare> fares(List<ReissueWire.PassengerFare> wire, Converter converter) {
        List<ConvertedFare> fares = new ArrayList<>();
        if (wire == null) {
            return fares;
        }
        for (ReissueWire.PassengerFare fare : wire) {
            if (fare == null) {
                continue;
            }
            int quantity = quantity(fare.passengerQuantity(), fare.passengerTypeCode());
            List<SegmentDetails> details = fare.segmentDetails() == null ? List.of() : fare.segmentDetails().stream()
                    .filter(java.util.Objects::nonNull)
                    .map(d -> new SegmentDetails(d.segmentRefId(), d.priceClassRefId(), d.baggageDetailsRefId(),
                            d.cabinCode(), d.rbd() == null ? "" : d.rbd())).toList();
            Converted tax = converter.convert(fare.paxTotalTaxAmount(), quantity);
            Converted base = converter.convert(fare.paxBaseAmount(), quantity);
            convertTaxes(fare.taxesAndFees(), converter, quantity);
            fares.add(new ConvertedFare(paxType(fare.passengerTypeCode()), quantity, tax, base, details));
        }
        fares.sort(Comparator.comparingInt(f -> paxOrder(f.typeCode())));
        return fares;
    }

    private static ConvertedPrice price(ReissueWire.Price wire, Converter converter) {
        if (wire == null) {
            return null;
        }
        ConvertedPrice price = new ConvertedPrice(converter.convert(wire.totalAmount(), null),
                converter.convert(wire.totalTaxAmount(), null), converter.convert(wire.totalBaseAmount(), null));
        convertTaxes(wire.taxesAndFees(), converter, null);
        return price;
    }

    private static ConvertedChange change(ReissueWire.ModifyPrice wire, Converter converter) {
        if (wire == null) {
            return null;
        }
        List<ConvertedPax> rows = new ArrayList<>();
        if (wire.passengerFareBreakdown() != null) {
            for (ReissueWire.PassengerAmount row : wire.passengerFareBreakdown()) {
                if (row == null) {
                    continue;
                }
                int quantity = quantity(row.passengerQuantity(), row.passengerTypeCode());
                List<ConvertedTax> taxes = new ArrayList<>();
                if (row.taxesAndFees() != null) {
                    row.taxesAndFees().stream().filter(java.util.Objects::nonNull).forEach(t ->
                            taxes.add(new ConvertedTax(t.code(), converter.convert(t.amount(), quantity))));
                }
                rows.add(new ConvertedPax(paxType(row.passengerTypeCode()), quantity,
                        converter.convert(row.paxBaseAmount(), quantity),
                        converter.convert(row.paxTotalTaxAmount(), quantity),
                        converter.convert(row.penalty(), quantity), taxes));
            }
        }
        rows.sort(Comparator.comparingInt(r -> paxOrder(r.typeCode())));
        // Figures that are not kept are converted too: legacy failed the answer on any figure it could not convert.
        converter.convert(wire.totalPayableWithoutPenalty(), null);
        convertTaxes(wire.taxesAndFees(), converter, null);
        return new ConvertedChange(converter.convert(wire.baseDifference(), null),
                converter.convert(wire.taxDifference(), null), converter.convert(wire.penalty(), null),
                converter.convert(wire.totalPayable(), null), rows);
    }

    private static void convertTaxes(List<ReissueWire.Tax> taxes, Converter converter, Integer quantity) {
        if (taxes != null) {
            taxes.stream().filter(java.util.Objects::nonNull).forEach(t -> converter.convert(t.amount(), quantity));
        }
    }

    /** Legacy {@code resolveQuantity}: a figure without a usable passenger count cannot be published. */
    private static int quantity(Integer stated, String type) {
        if (stated == null || stated <= 0) {
            throw new Unmappable("core-services stated no usable passengerQuantity for " + type);
        }
        return stated;
    }

    static String paxType(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String type = code.trim().toUpperCase(Locale.ROOT);
        return PAX_TYPES.contains(type) ? type : null;
    }

    private static int paxOrder(String type) {
        int index = type == null ? -1 : PAX_ORDER.indexOf(type);
        return index < 0 ? 3 : index;
    }

    // ---------------------------------------------------------------- itinerary

    private static Segment segment(ReissueWire.FlightSegment s) {
        return new Segment(airport(s.origin()), airport(s.destination()), s.departureDateTime(), s.arrivalDateTime(),
                s.departureTerminal(), s.arrivalTerminal(), s.flightTime() == null ? 0 : s.flightTime(),
                carrier(s.operatingCarrierCode(), s.operatingFlightNumber()),
                carrier(s.marketingCarrierCode(), s.marketingFlightNumber()),
                // The wire has no plating carrier; legacy used the operating one.
                carrier(s.operatingCarrierCode(), null), s.equipment(), null);
    }

    private static Airport airport(String code) {
        return code == null || code.isBlank() ? null : new Airport(code.trim().toUpperCase(Locale.ROOT), null, null,
                null);
    }

    private static Carrier carrier(String code, String flightNumber) {
        return code == null || code.isBlank() ? null
                : new Carrier(code.trim().toUpperCase(Locale.ROOT), null, flightNumber, null);
    }

    /** Legacy {@code FlightReferenceNamesPopulator}: airport, city, country and airline names, and airline types. */
    public Map<String, Segment> nameSegments(Map<String, Segment> segments) {
        Set<String> airportCodes = new HashSet<>();
        Set<String> airlineCodes = new HashSet<>();
        segments.values().forEach(s -> {
            for (Airport a : new Airport[]{s.origin(), s.destination()}) {
                if (a != null && a.airportCode() != null) {
                    airportCodes.add(a.airportCode().trim().toUpperCase(Locale.ROOT));
                }
            }
            for (Carrier c : new Carrier[]{s.marketingCarrier(), s.operatingCarrier(), s.platingCarrier()}) {
                if (c != null && c.code() != null) {
                    airlineCodes.add(c.code().trim().toUpperCase(Locale.ROOT));
                }
            }
        });
        Map<String, ReissueRepository.AirportRow> airports = repository.airports(airportCodes);
        Map<String, PricingDataRepository.Airline> airlines = pricingData.airlines(airlineCodes);
        Map<String, Segment> named = new LinkedHashMap<>();
        segments.forEach((id, s) -> named.put(id, new Segment(name(s.origin(), airports),
                name(s.destination(), airports), s.departureDateTime(), s.arrivalDateTime(), s.departureTerminal(),
                s.arrivalTerminal(), s.flightTimeInMinutes(), name(s.operatingCarrier(), airlines),
                name(s.marketingCarrier(), airlines), name(s.platingCarrier(), airlines), s.equipment(),
                s.availableSeats())));
        return named;
    }

    private static Airport name(Airport airport, Map<String, ReissueRepository.AirportRow> airports) {
        if (airport == null || airport.airportCode() == null) {
            return airport;
        }
        ReissueRepository.AirportRow row = airports.get(airport.airportCode().trim().toUpperCase(Locale.ROOT));
        if (row == null) {
            return airport;
        }
        return new Airport(airport.airportCode(), blank(airport.airportName()) ? trim(row.airportName())
                : airport.airportName(), blank(airport.cityName()) ? trim(row.cityName()) : airport.cityName(),
                blank(airport.countryName()) ? trim(row.countryName()) : airport.countryName());
    }

    private static Carrier name(Carrier carrier, Map<String, PricingDataRepository.Airline> airlines) {
        if (carrier == null || carrier.code() == null) {
            return carrier;
        }
        PricingDataRepository.Airline airline = airlines.get(carrier.code().trim().toUpperCase(Locale.ROOT));
        if (airline == null) {
            return carrier;
        }
        return new Carrier(carrier.code(), blank(carrier.name()) ? trim(airline.name()) : carrier.name(),
                carrier.flightNumber(), carrier.airlineType() == null ? airline.type() : carrier.airlineType());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String trim(String value) {
        return blank(value) ? null : value.trim();
    }

    // ---------------------------------------------------------------- trip type and cabins

    /** The booking's own trip type label. */
    public static String tripType(ReissueBooking booking) {
        return switch (booking.book().tripType()) {
            case 1 -> "OneWay";
            case 2 -> "RoundTrip";
            case 3 -> "MultiCity";
            default -> "";
        };
    }

    /**
     * Legacy {@code tripTypeOf(booking, graph)}: a round trip stays one only when the first offer's second journey is
     * its first reversed; otherwise it becomes multi-city.
     */
    public static String tripType(ReissueBooking booking, Graph graph) {
        String booked = tripType(booking);
        if (!"RoundTrip".equals(booked) || graph.offers() == null || graph.offers().isEmpty()) {
            return booked;
        }
        List<String[]> ends = journeyEnds(graph, graph.offers().values().iterator().next());
        if (ends == null) {
            return booked;
        }
        boolean reversed = ends.size() == 2 && ends.get(1)[0].equalsIgnoreCase(ends.get(0)[1])
                && ends.get(1)[1].equalsIgnoreCase(ends.get(0)[0]);
        return reversed ? "RoundTrip" : "MultiCity";
    }

    private static List<String[]> journeyEnds(Graph graph, Offer offer) {
        if (offer == null || offer.journeyReferenceIds() == null || graph.journeys() == null
                || graph.segments() == null) {
            return null;
        }
        List<String[]> ends = new ArrayList<>();
        for (String id : offer.journeyReferenceIds()) {
            Journey journey = graph.journeys().get(id);
            if (journey == null || journey.segmentReferenceIds() == null || journey.segmentReferenceIds().isEmpty()) {
                return null;
            }
            Segment first = graph.segments().get(journey.segmentReferenceIds().getFirst());
            Segment last = graph.segments().get(journey.segmentReferenceIds().getLast());
            String origin = first == null || first.origin() == null ? null : first.origin().airportCode();
            String destination = last == null || last.destination() == null ? null : last.destination().airportCode();
            if (blank(origin) || blank(destination)) {
                return null;
            }
            ends.add(new String[]{origin.trim(), destination.trim()});
        }
        return ends;
    }

    /** Legacy {@code applyJourneyCabinClasses}: each journey's cabin from the first adult's first segment with one. */
    public static Graph withJourneyCabins(Graph graph) {
        if (graph.journeys() == null || graph.journeys().isEmpty()) {
            return graph;
        }
        Map<String, String> cabins = adultCabins(graph.offers() == null ? List.of() : graph.offers().values());
        Map<String, Journey> journeys = new LinkedHashMap<>();
        graph.journeys().forEach((id, journey) -> journeys.put(id, journey.withCabinClass(cabinOf(journey, cabins))));
        return graph.withJourneys(journeys);
    }

    /** The cabin this offer sells on the journey, never another offer's. */
    public static String offerCabin(Offer offer, Journey journey) {
        return journey == null ? null : cabinOf(journey, adultCabins(List.of(offer)));
    }

    private static String cabinOf(Journey journey, Map<String, String> cabins) {
        if (journey.segmentReferenceIds() == null) {
            return null;
        }
        for (String segmentId : journey.segmentReferenceIds()) {
            String cabin = cabins.get(segmentId);
            if (!blank(cabin)) {
                return cabin;
            }
        }
        return null;
    }

    private static Map<String, String> adultCabins(java.util.Collection<Offer> offers) {
        Map<String, String> cabins = new LinkedHashMap<>();
        for (Offer offer : offers) {
            if (offer == null || offer.passengerFareBreakdowns() == null) {
                continue;
            }
            for (PassengerFare fare : offer.passengerFareBreakdowns()) {
                if (fare == null || !("ADT".equals(fare.typeCode()) || "A".equals(fare.typeCode()))
                        || fare.segmentDetails() == null) {
                    continue;
                }
                for (SegmentDetails detail : fare.segmentDetails()) {
                    if (detail != null && !blank(detail.segmentReferenceId()) && !blank(detail.cabinClass())) {
                        cabins.putIfAbsent(detail.segmentReferenceId(), detail.cabinClass().trim());
                    }
                }
            }
        }
        return cabins;
    }
}
