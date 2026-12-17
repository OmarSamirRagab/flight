package com.odeysys.common.reissue.service;

import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.model.RuleFacts;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import com.odeysys.common.flight.service.RuleMatcher;
import com.odeysys.common.reissue.dto.ReissueGraph.Carrier;
import com.odeysys.common.reissue.dto.ReissueGraph.FareMeta;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Journey;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.PassengerFare;
import com.odeysys.common.reissue.dto.ReissueGraph.PaxFareMeta;
import com.odeysys.common.reissue.dto.ReissueGraph.PaxPricing;
import com.odeysys.common.reissue.dto.ReissueGraph.Pricing;
import com.odeysys.common.reissue.dto.ReissueGraph.Segment;
import com.odeysys.common.reissue.dto.ReissueGraph.SegmentDetails;
import com.odeysys.common.reissue.model.ReissueActor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The price of a reissue, legacy {@code ReissueNegativeComponentMarkup} and {@code ReissueRuleEngineApplier}:
 * <ul>
 *   <li>markup: the exact absolute value of every negative base or tax, per passenger row, so the agent pays zero for
 *       it; never on the penalty or the fee;</li>
 *   <li>change fee: the highest matching reissue service charge rule (type 4) per passenger, times the passengers of
 *       the type;</li>
 *   <li>total payable: base + tax + penalty + change fee + markup, signed, never clamped; an offer whose total is not
 *       above zero, or whose penalty is negative, is dropped: a reissue never pays money back.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReissuePricer {

    private final PricingRuleRepository rules;

    // ---------------------------------------------------------------- markup on negative components

    /** Sets {@code markup} on every priced offer and its rows. */
    public static Graph withNegativeMarkup(Graph graph, String currency) {
        return mapOffers(graph, offer -> offer.reissuePricing() == null ? offer
                : offer.withPricing(markup(offer.reissuePricing(), currency)));
    }

    private static Pricing markup(Pricing pricing, String currency) {
        BigDecimal total = BigDecimal.ZERO;
        boolean hasRows = false;
        List<PaxPricing> rows = new ArrayList<>();
        if (pricing.passengerFareBreakdowns() != null) {
            for (PaxPricing row : pricing.passengerFareBreakdowns()) {
                if (row == null) {
                    rows.add(null);
                    continue;
                }
                hasRows = true;
                BigDecimal rowMarkup = negativePart(row.additionalTotalBaseAmount())
                        .add(negativePart(row.additionalTotalTaxesAndFeesAmount()));
                rows.add(row.with(row.additionalTotalBaseAmount(), row.changeFee(), new Money(rowMarkup, currency)));
                total = total.add(rowMarkup);
            }
        }
        if (!hasRows) {
            total = negativePart(pricing.additionalTotalBaseAmount())
                    .add(negativePart(pricing.additionalTotalTaxesAndFeesAmount()));
        }
        return pricing.with(pricing.additionalTotalBaseAmount(), pricing.changeFee(), new Money(total, currency),
                pricing.totalPayable(), pricing.passengerFareBreakdowns() == null ? null : rows);
    }

    private static BigDecimal negativePart(Money figure) {
        BigDecimal amount = figure == null ? null : figure.amount();
        return amount == null || amount.signum() >= 0 ? BigDecimal.ZERO : amount.negate();
    }

    /** Legacy {@code hasNegativeComponent}: {@code TT_TS_REISSUE_BOOKING_HISTORY.IS_NEGATIVE_REISSUE}. */
    public static boolean hasNegativeComponent(Graph graph) {
        return graph != null && graph.offers() != null && graph.offers().values().stream()
                .map(o -> o == null || o.reissuePricing() == null ? null : amount(o.reissuePricing().markup()))
                .anyMatch(markup -> markup != null && markup.signum() > 0);
    }

    /**
     * For a response: each offer's and row's markup goes into the shown base and the {@code markup} fields go, as
     * search shows markup inside the base fare. Never stored.
     */
    public static Graph foldIntoBase(Graph graph) {
        return mapOffers(graph, offer -> {
            Pricing pricing = offer.reissuePricing();
            if (pricing == null) {
                return offer;
            }
            List<PaxPricing> rows = pricing.passengerFareBreakdowns() == null ? null
                    : pricing.passengerFareBreakdowns().stream().map(row -> row == null ? null
                    : row.with(withMarkup(row.additionalTotalBaseAmount(), row.markup()), row.changeFee(), null))
                    .toList();
            return offer.withPricing(pricing.with(withMarkup(pricing.additionalTotalBaseAmount(), pricing.markup()),
                    pricing.changeFee(), null, pricing.totalPayable(), rows));
        });
    }

    private static Money withMarkup(Money base, Money markup) {
        BigDecimal markupAmount = markup == null ? null : markup.amount();
        if (markupAmount == null || markupAmount.signum() == 0) {
            return base;
        }
        BigDecimal baseAmount = base == null || base.amount() == null ? BigDecimal.ZERO : base.amount();
        String currency = base != null && base.currency() != null ? base.currency() : markup.currency();
        return new Money(baseAmount.add(markupAmount), currency);
    }

    /** The real base and markup, signed into the offer's metadata before the response folds them. */
    public static FareMeta fareMeta(Pricing pricing) {
        if (pricing == null) {
            return null;
        }
        List<PaxFareMeta> rows = pricing.passengerFareBreakdowns() == null ? List.of()
                : pricing.passengerFareBreakdowns().stream().filter(Objects::nonNull)
                .map(r -> new PaxFareMeta(r.typeCode(), amount(r.additionalTotalBaseAmount()), amount(r.markup())))
                .toList();
        return new FareMeta(amount(pricing.additionalTotalBaseAmount()), amount(pricing.markup()), rows);
    }

    /**
     * Cache-offer: the signed base and markup back on the pricing the browser sent, whose shown base includes the
     * markup. Empty when its rows do not match the signed ones.
     */
    public static java.util.Optional<Pricing> restore(Pricing pricing, FareMeta fare) {
        if (pricing == null) {
            return java.util.Optional.empty();
        }
        List<PaxPricing> rows = pricing.passengerFareBreakdowns() == null ? List.of()
                : pricing.passengerFareBreakdowns().stream().filter(Objects::nonNull).toList();
        if (fare == null) {
            // Signed without figures: no markup, whatever the browser sent.
            return java.util.Optional.of(pricing.with(pricing.additionalTotalBaseAmount(), pricing.changeFee(), null,
                    pricing.totalPayable(), rows.stream().map(r -> r.with(r.additionalTotalBaseAmount(),
                            r.changeFee(), null)).toList()));
        }
        List<PaxFareMeta> signed = fare.passengers() == null ? List.of() : fare.passengers();
        if (rows.size() != signed.size()) {
            return java.util.Optional.empty();
        }
        for (int i = 0; i < rows.size(); i++) {
            if (signed.get(i) == null || !Objects.equals(rows.get(i).typeCode(), signed.get(i).typeCode())) {
                return java.util.Optional.empty();
            }
        }
        String currency = pricing.additionalTotalBaseAmount() != null
                && pricing.additionalTotalBaseAmount().currency() != null
                ? pricing.additionalTotalBaseAmount().currency()
                : pricing.totalPayable() == null ? null : pricing.totalPayable().currency();
        List<PaxPricing> restored = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            restored.add(rows.get(i).with(money(signed.get(i).baseAmount(), currency), rows.get(i).changeFee(),
                    money(signed.get(i).markup(), currency)));
        }
        return java.util.Optional.of(pricing.with(money(fare.baseAmount(), currency), pricing.changeFee(),
                money(fare.markup(), currency), pricing.totalPayable(), restored));
    }

    private static Money money(BigDecimal amount, String currency) {
        return amount == null ? null : new Money(amount, currency);
    }

    // ---------------------------------------------------------------- change fee and total

    /**
     * Legacy {@code applyRules}: the change fee, the total, and only the offers that can be booked. Run after
     * {@link #withNegativeMarkup} and with the segment names filled in, which the rules match on.
     */
    public Graph priced(Graph graph, ReissueActor actor) {
        if (graph == null || actor == null || graph.offers() == null) {
            return graph;
        }
        List<PricingRule> reissueRules = reissueRules();
        Map<String, Offer> offers = new LinkedHashMap<>();
        boolean dropped = false;
        for (Map.Entry<String, Offer> entry : graph.offers().entrySet()) {
            Offer offer = entry.getValue();
            if (offer != null && offer.reissuePricing() != null) {
                offer = offer.withPricing(total(fee(offer, graph, actor, reissueRules), actor.currency()));
            }
            if (bookable(offer)) {
                offers.put(entry.getKey(), offer);
            } else {
                dropped = true;
            }
        }
        Graph priced = graph.withOffers(offers);
        return dropped ? ReissueOfferMapper.withJourneyCabins(priced) : priced;
    }

    private List<PricingRule> reissueRules() {
        try {
            return rules.activeRules().stream().filter(r -> r.type() == PricingRule.REISSUE_SERVICE_CHARGE).toList();
        } catch (RuntimeException e) {
            // Legacy fired in a try: the fee stays zero rather than blocking the reissue.
            log.error("[ReissuePricer][reissueRules] reissue service charge rules not read, charge stays zero", e);
            return List.of();
        }
    }

    private static Pricing fee(Offer offer, Graph graph, ReissueActor actor, List<PricingRule> reissueRules) {
        Pricing pricing = offer.reissuePricing();
        String currency = actor.currency();
        Money zero = new Money(BigDecimal.ZERO, currency);
        List<PaxPricing> rows = pricing.passengerFareBreakdowns() == null ? null
                : pricing.passengerFareBreakdowns().stream()
                .map(r -> r == null ? null : r.with(r.additionalTotalBaseAmount(), zero, r.markup())).toList();
        if (rows == null || rows.isEmpty()) {
            return pricing.with(pricing.additionalTotalBaseAmount(), zero, pricing.markup(), pricing.totalPayable(),
                    rows);
        }
        Map<String, Double> perPassenger;
        try {
            perPassenger = fees(offer, graph, actor, reissueRules);
        } catch (RuntimeException e) {
            log.error("[ReissuePricer][fee] reissue service charge rules not applied, charge stays zero", e);
            return pricing.with(pricing.additionalTotalBaseAmount(), zero, pricing.markup(), pricing.totalPayable(),
                    rows);
        }
        BigDecimal blockFee = BigDecimal.ZERO;
        List<PaxPricing> charged = new ArrayList<>();
        for (PaxPricing row : rows) {
            double fee = row == null ? 0 : perPassenger.getOrDefault(family(row.typeCode()), 0d);
            if (row == null || fee <= 0d) {
                charged.add(row);
                continue;
            }
            BigDecimal rowFee = BigDecimal.valueOf(fee).multiply(BigDecimal.valueOf(Math.max(row.numberOfPassengers(),
                    0)));
            charged.add(row.with(row.additionalTotalBaseAmount(), new Money(rowFee, currency), row.markup()));
            blockFee = blockFee.add(rowFee);
        }
        return pricing.with(pricing.additionalTotalBaseAmount(), new Money(blockFee, currency), pricing.markup(),
                pricing.totalPayable(), charged);
    }

    private static Pricing total(Pricing pricing, String currency) {
        if (!statesAChangePrice(pricing)) {
            return pricing;
        }
        BigDecimal total = decimal(pricing.additionalTotalBaseAmount())
                .add(decimal(pricing.additionalTotalTaxesAndFeesAmount()))
                .add(decimal(pricing.supplierPenalty()))
                .add(decimal(pricing.changeFee()))
                .add(decimal(pricing.markup()));
        return pricing.with(pricing.additionalTotalBaseAmount(), pricing.changeFee(), pricing.markup(),
                new Money(total, currency), pricing.passengerFareBreakdowns());
    }

    /** The supplier priced the change: it states the base, tax or penalty. */
    public static boolean statesAChangePrice(Pricing pricing) {
        return pricing != null && (amount(pricing.additionalTotalBaseAmount()) != null
                || amount(pricing.additionalTotalTaxesAndFeesAmount()) != null
                || amount(pricing.supplierPenalty()) != null);
    }

    /** Legacy {@code isBookable}: an unpriced offer is not judged; a priced one needs a total above zero. */
    static boolean bookable(Offer offer) {
        Pricing pricing = offer == null ? null : offer.reissuePricing();
        BigDecimal total = statesAChangePrice(pricing) ? amount(pricing.totalPayable()) : null;
        if (total == null) {
            return true;
        }
        BigDecimal penalty = amount(pricing.supplierPenalty());
        return total.signum() > 0 && (penalty == null || penalty.signum() >= 0);
    }

    // ---------------------------------------------------------------- the rule facts

    /** The highest matching fee per passenger family (ADT, CHD, INF). */
    private static Map<String, Double> fees(Offer offer, Graph graph, ReissueActor actor, List<PricingRule> rules) {
        List<Segment> segments = segmentsOf(offer, graph);
        RuleFacts facts = new RuleFacts(actor.countryId(), blankToNull(actor.agencyId()),
                blankToNull(actor.branchId()), LocalDate.now(), segments.size(), attributes(offer, graph, actor,
                segments));
        Map<String, double[]> fares = new HashMap<>();
        if (offer.passengerFareBreakdowns() != null) {
            for (PassengerFare fare : offer.passengerFareBreakdowns()) {
                String family = fare == null ? null : family(fare.typeCode());
                if (family == null) {
                    continue;
                }
                int passengers = Math.max(fare.numberOfPassengers(), 1);
                double base = doubleOf(fare.totalBaseAmount()) / passengers;
                fares.put(family, new double[]{base + doubleOf(fare.totalTaxesAndFeesAmount()) / passengers, base});
            }
        }
        Map<String, Double> highest = new HashMap<>();
        for (PricingRule rule : rules) {
            if (!RuleMatcher.matches(rule, facts)) {
                continue;
            }
            for (String family : List.of("ADT", "CHD", "INF")) {
                double[] fare = fares.getOrDefault(family, new double[]{0, 0});
                for (double value : charges(rule, family, fare[0], fare[1], segments.size())) {
                    highest.merge(family, value, Math::max);
                }
            }
        }
        return highest;
    }

    /** Legacy reissue DRL right-hand side: a fixed amount, or a percentage of the total or base fare. */
    static List<Double> charges(PricingRule rule, String family, double totalFare, double baseFare, int segments) {
        List<Double> values = new ArrayList<>();
        if (!rule.bySegment()) {
            PricingRule.PaxCharge charge = chargeOf(family, rule.adult(), rule.child(), rule.infant());
            if (charge.amountType() != null) {
                values.add(amount(charge, totalFare, baseFare));
            }
            return values;
        }
        for (PricingRule.SegmentCharge row : rule.segmentCharges()) {
            if (row.segments() == segments) {
                values.add(amount(chargeOf(family, row.adult(), row.child(), row.infant()), totalFare, baseFare));
            }
        }
        return values;
    }

    private static PricingRule.PaxCharge chargeOf(String family, PricingRule.PaxCharge adult,
                                                  PricingRule.PaxCharge child, PricingRule.PaxCharge infant) {
        return switch (family) {
            case "CHD" -> child;
            case "INF" -> infant;
            default -> adult;
        };
    }

    private static double amount(PricingRule.PaxCharge charge, double totalFare, double baseFare) {
        double value = charge.value() == null ? 0 : charge.value().doubleValue();
        if (charge.amountType() != null && charge.amountType() == 0) {
            return switch (charge.fareType() == null ? -1 : charge.fareType()) {
                case 0 -> totalFare * value / 100;
                case 1 -> baseFare * value / 100;
                default -> 0;
            };
        }
        return value;
    }

    /** Legacy {@code prepareRulesFlightBean}: the facts come from the new offer, the scope from the agent. */
    private static Map<String, Object> attributes(Offer offer, Graph graph, ReissueActor actor,
                                                  List<Segment> segments) {
        Map<String, Object> f = new HashMap<>();
        f.put("branchBooking", actor.adminContext() ? "Yes" : "No");
        f.put("importPnr", "No");
        f.put("crossSellingPath", "No");
        f.put("forEx", forEx(offer, actor) ? "Yes" : "No");
        f.put("supplier", offer.properties() == null ? null : offer.properties().supplierName());
        f.put("tripType", graph.tripType());
        f.put("cabinClass", cabinClass(offer, graph));
        f.put("rbd", rbd(offer));
        f.put("baseFare", offer.priceDetails() == null ? 0d : doubleOf(offer.priceDetails().totalBaseAmount()));
        int[] counts = new int[3];
        if (offer.passengerFareBreakdowns() != null) {
            for (PassengerFare fare : offer.passengerFareBreakdowns()) {
                String family = fare == null ? null : family(fare.typeCode());
                if (family != null) {
                    counts[List.of("ADT", "CHD", "INF").indexOf(family)] += Math.max(fare.numberOfPassengers(), 0);
                }
            }
        }
        f.put("noOfPaxAdult", counts[0]);
        f.put("noOfPaxChild", counts[1]);
        f.put("noOfPaxInfant", counts[2]);
        if (segments.isEmpty()) {
            return f;
        }
        Set<String> carriers = new LinkedHashSet<>();
        segments.forEach(s -> {
            Carrier c = s.marketingCarrier() != null ? s.marketingCarrier() : s.platingCarrier();
            if (c != null && c.code() != null && !c.code().isBlank()) {
                carriers.add(c.code().trim().toUpperCase(Locale.ROOT));
            }
        });
        f.put("excludeMultiCarrier", carriers.size() > 1 ? "Yes" : "");
        Segment first = segments.getFirst();
        List<Journey> journeys = journeysOf(offer, graph);
        Segment last = "RoundTrip".equals(graph.tripType()) && !journeys.isEmpty()
                ? graph.segments().get(journeys.getFirst().segmentReferenceIds().getLast()) : segments.getLast();
        Carrier carrier = first.platingCarrier() != null ? first.platingCarrier() : first.marketingCarrier();
        if (carrier != null) {
            f.put("airlineName", carrier.name());
            f.put("airlineCode", carrier.code());
        }
        int airlineType = carrier == null || carrier.airlineType() == null ? 0 : carrier.airlineType();
        f.put("airlineType", airlineType == 0 ? List.of("LCC") : airlineType == 1 ? List.of("GDS")
                : List.of("GDS", "LCC"));
        List<Integer> flightNumbers = new ArrayList<>();
        segments.forEach(s -> {
            Carrier c = s.marketingCarrier() != null ? s.marketingCarrier() : s.platingCarrier();
            String number = c == null || c.flightNumber() == null ? "" : c.flightNumber().trim();
            if (!number.isEmpty() && number.chars().allMatch(Character::isDigit)) {
                flightNumbers.add(Integer.valueOf(number));
            }
        });
        f.put("flightNo", flightNumbers);
        String originCountry = null;
        String destinationCountry = null;
        if (first.origin() != null) {
            f.put("originAirport", first.origin().airportCode());
            f.put("originCity", blankToNull(first.origin().cityName()));
            originCountry = first.origin().countryName();
            f.put("originCountry", originCountry);
        }
        if (last != null && last.destination() != null) {
            f.put("destinationAirport", last.destination().airportCode());
            f.put("destinationCity", blankToNull(last.destination().cityName()));
            destinationCountry = last.destination().countryName();
            f.put("destinationCountry", destinationCountry);
        }
        f.put("journeyType", originCountry == null || originCountry.isBlank() || destinationCountry == null
                || destinationCountry.isBlank() ? List.of()
                : List.of(originCountry.equalsIgnoreCase(destinationCountry) ? "Domestic" : "International"));
        dates(f, graph, journeys, segments);
        f.put("pcc", offer.properties() == null ? null : offer.properties().credentialName());
        f.put("flightType", journeys.stream().anyMatch(j -> j.segmentReferenceIds() != null
                && j.segmentReferenceIds().size() > 1) ? "TRANSIT" : "DIRECT");
        f.put("nationality", "");
        return f;
    }

    private static void dates(Map<String, Object> f, Graph graph, List<Journey> journeys, List<Segment> segments) {
        LocalDate today = LocalDate.now();
        f.put("bookingStartDate", today);
        f.put("bookingEndDate", today);
        LocalDate start = date(segments.getFirst().departureDateTime());
        LocalDate end = date(segments.getLast().arrivalDateTime());
        f.put("travelStartDate", start);
        f.put("travelEndDate", end);
        if (start != null) {
            f.put("validDays", start.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        }
        List<String> outbound = new ArrayList<>();
        if ("RoundTrip".equals(graph.tripType())) {
            if (!journeys.isEmpty()) {
                outbound.addAll(days(journeys.getFirst(), graph));
            }
            f.put("blackoutInboundDateList", journeys.size() < 2 ? new ArrayList<>() : days(journeys.get(1), graph));
        } else {
            journeys.forEach(j -> outbound.addAll(days(j, graph)));
        }
        f.put("blackoutOutboundDateList", outbound);
        if ("MultiCity".equals(graph.tripType())) {
            f.put("noOfDays", outbound.size());
        } else if (start != null && end != null) {
            f.put("noOfDays", (int) ChronoUnit.DAYS.between(start, end) + 1);
        }
    }

    private static List<String> days(Journey journey, Graph graph) {
        List<String> days = new ArrayList<>();
        if (graph.segments() == null || journey.segmentReferenceIds() == null
                || journey.segmentReferenceIds().isEmpty()) {
            return days;
        }
        Segment first = graph.segments().get(journey.segmentReferenceIds().getFirst());
        Segment last = graph.segments().get(journey.segmentReferenceIds().getLast());
        LocalDate from = first == null ? null : date(first.departureDateTime());
        LocalDate to = last == null ? null : date(last.arrivalDateTime());
        if (from == null || to == null) {
            return days;
        }
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.add(day.toString());
        }
        return days;
    }

    private static LocalDate date(String dateTime) {
        if (dateTime == null || dateTime.isBlank()) {
            return null;
        }
        try {
            String value = dateTime.trim();
            return value.length() > 10 ? LocalDateTime.parse(value.substring(0, 19)).toLocalDate()
                    : LocalDate.parse(value);
        } catch (RuntimeException e) {
            try {
                return LocalDate.parse(dateTime.trim().substring(0, 10));
            } catch (RuntimeException unreadable) {
                return null;
            }
        }
    }

    private static boolean forEx(Offer offer, ReissueActor actor) {
        Metadata metadata = offer.metadata();
        Pricing supplier = metadata == null || metadata.supplierPrices() == null ? null
                : metadata.supplierPrices().reissuePricing();
        String supplierCurrency = supplier == null || supplier.totalPayable() == null ? null
                : blankToNull(supplier.totalPayable().currency());
        String agencyCurrency = blankToNull(actor.currency());
        return supplierCurrency != null && agencyCurrency != null && !supplierCurrency.equalsIgnoreCase(agencyCurrency);
    }

    private static String cabinClass(Offer offer, Graph graph) {
        String cabin = null;
        for (Journey journey : journeysOf(offer, graph)) {
            cabin = ReissueOfferMapper.offerCabin(offer, journey);
            if (cabin != null && !cabin.isBlank()) {
                break;
            }
        }
        if (cabin == null || cabin.isBlank()) {
            return null;
        }
        String upper = cabin.toUpperCase(Locale.ROOT);
        return upper.contains("PREMIUM") ? "PREMIUM ECONOMY" : upper.contains("FIRST") ? "FIRST CLASS" : upper;
    }

    private static String rbd(Offer offer) {
        if (offer.passengerFareBreakdowns() == null) {
            return null;
        }
        List<String> codes = new ArrayList<>();
        for (PassengerFare fare : offer.passengerFareBreakdowns()) {
            if (fare == null || fare.segmentDetails() == null || !"ADT".equals(fare.typeCode())) {
                continue;
            }
            for (SegmentDetails detail : fare.segmentDetails()) {
                if (detail != null && detail.rbd() != null && !detail.rbd().isBlank()) {
                    codes.add(detail.rbd().trim());
                }
            }
        }
        return String.join(",", codes);
    }

    static List<Journey> journeysOf(Offer offer, Graph graph) {
        List<Journey> journeys = new ArrayList<>();
        if (graph.journeys() == null || offer == null || offer.journeyReferenceIds() == null) {
            return journeys;
        }
        offer.journeyReferenceIds().forEach(id -> {
            Journey journey = graph.journeys().get(id);
            if (journey != null) {
                journeys.add(journey);
            }
        });
        return journeys;
    }

    static List<Segment> segmentsOf(Offer offer, Graph graph) {
        List<Segment> segments = new ArrayList<>();
        if (graph.segments() == null) {
            return segments;
        }
        for (Journey journey : journeysOf(offer, graph)) {
            if (journey.segmentReferenceIds() != null) {
                journey.segmentReferenceIds().forEach(id -> {
                    Segment segment = graph.segments().get(id);
                    if (segment != null) {
                        segments.add(segment);
                    }
                });
            }
        }
        return segments;
    }

    // ---------------------------------------------------------------- helpers

    private static Graph mapOffers(Graph graph, java.util.function.UnaryOperator<Offer> change) {
        if (graph == null || graph.offers() == null) {
            return graph;
        }
        Map<String, Offer> offers = new LinkedHashMap<>();
        graph.offers().forEach((id, offer) -> offers.put(id, offer == null ? null : change.apply(offer)));
        return graph.withOffers(offers);
    }

    /** Legacy matched ADT/A, CHD/CNN/C and INF/IN alike. */
    static String family(String typeCode) {
        if (typeCode == null) {
            return null;
        }
        return switch (typeCode) {
            case "ADT", "A" -> "ADT";
            case "CHD", "CNN", "C" -> "CHD";
            case "INF", "IN" -> "INF";
            default -> null;
        };
    }

    static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }

    private static BigDecimal decimal(Money money) {
        return money == null || money.amount() == null ? BigDecimal.ZERO : money.amount();
    }

    private static double doubleOf(Money money) {
        return money == null || money.amount() == null ? 0d : money.amount().doubleValue();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
