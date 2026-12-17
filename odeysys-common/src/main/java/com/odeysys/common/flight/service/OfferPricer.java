package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.model.RuleFacts;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The pricing stage of a flight search (port of legacy {@code FlightWSService} steps "apply rules", "agency markup"
 * and "offers", with {@code RuleSimulationHelper} arithmetic). Amounts are computed in {@code double} like legacy so
 * prices match it to the last digit.
 * <ol>
 *   <li>markup rules: per passenger, the sum of all matching markups;</li>
 *   <li>discount rules: the sum, service-charge rules: the largest; percentages are taken on fare + markup;</li>
 *   <li>per type: ceil(per passenger) x passengers; totals ceil'ed; selling price = ceil(supplier total + markup +
 *       service charge);</li>
 *   <li>agency (staff) markup from the settings screen, multiplied by the passenger count also when it is a
 *       percentage of the all-passenger price (legacy behaviour, kept on purpose);</li>
 *   <li>the discount offer of the largest adult or infant discount rule.</li>
 * </ol>
 * Offers with an airport unknown to {@code TT_AIRPORT_DETAILS} or no carrier are dropped, as in legacy.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfferPricer {

    private final PricingRuleRepository rules;
    private final PricingDataRepository data;

    /**
     * @param agencyGroupId   session agency group (legacy agentId); also the rules' {@code agencyId}
     * @param bookingFrom     session {@code bookingFrom} (1 = agency, other = branch)
     * @param decimalCount    session {@code actualDecimalCount} (at least 2 is used)
     * @param credentialNames credential name by id, for the {@code pcc} attribute
     */
    public record Context(String countryId, int agencyGroupId, String branchId, int userId, Integer bookingFrom,
                          int decimalCount, String agencyCurrency, FlightSearchQuery query,
                          Map<Integer, String> credentialNames, LocalDate today) {
    }

    /**
     * What the rules see differently for an imported PNR (legacy {@code processRulesFlightBeanImportPnr}).
     *
     * @param tripType    legacy trip type of the itinerary: two journeys there and back are a {@code RoundTrip} here,
     *                    although the PNR is shown and booked as multi-city
     * @param nationality country name of the first passenger, "" when unknown
     */
    public record ImportFacts(String tripType, String nationality, List<String> fareBases, String dealCode,
                              boolean negotiated) {
    }

    public List<FlightOffer> price(List<FlightOffer> offers, Context ctx) {
        return price(offers, ctx, null);
    }

    /** Prices an imported PNR; empty when the rules could not price it. */
    public Optional<FlightOffer> priceImported(FlightOffer offer, Context ctx, ImportFacts imported) {
        return price(List.of(offer), ctx, imported).stream().findFirst();
    }

    private List<FlightOffer> price(List<FlightOffer> offers, Context ctx, ImportFacts imported) {
        if (offers.isEmpty()) {
            return offers;
        }
        List<PricingRule> activeRules = rules.activeRules();
        Map<String, Boolean> ruleStatus = rules.ruleEngineStatusBySupplier();
        Set<String> airportCodes = new HashSet<>();
        Set<String> airlineCodes = new HashSet<>();
        for (FlightOffer offer : offers) {
            airlineCodes.add(upper(plating(offer)));
            offer.journeys().forEach(j -> j.segments().forEach(s -> {
                airportCodes.add(s.origin());
                airportCodes.add(s.destination());
            }));
        }
        FlightSearchQuery.Leg first = ctx.query().legs().getFirst();
        airportCodes.add(first.origin());
        String routeEnd = imported == null ? first.destination() : ctx.query().legs().getLast().destination();
        airportCodes.add(routeEnd);
        Map<String, PricingDataRepository.Airport> airports = data.airports(airportCodes);
        Map<String, PricingDataRepository.Airline> airlines = data.airlines(airlineCodes);

        PricingDataRepository.Airport searchOrigin = airports.get(first.origin());
        PricingDataRepository.Airport searchDestination = airports.get(routeEnd);
        // Legacy: domestic when the searched origin and destination airports are in the same country.
        int domOrInternational = searchOrigin != null && searchDestination != null && searchOrigin.countryId() != null
                && searchOrigin.countryId().equals(searchDestination.countryId()) ? 0 : 1;
        List<PricingDataRepository.AgencyMarkup> agencyMarkups =
                data.agencyMarkups(ctx.agencyGroupId(), ctx.userId(), domOrInternational);
        List<PricingDataRepository.DiscountOffer> discountOffers = data.activeOffers();

        List<FlightOffer> priced = new ArrayList<>();
        for (FlightOffer offer : offers) {
            String plating = plating(offer);
            if (plating == null || plating.isEmpty() || hasUnknownAirport(offer, airports)) {
                continue;
            }
            try {
                RuleFacts facts = facts(offer, ctx, plating, airlines.get(upper(plating)), airports,
                        searchOrigin, searchDestination);
                if (imported != null) {
                    facts.attributes().putAll(importAttributes(offer, imported, airports));
                }
                boolean rulesEnabled = ruleStatus.getOrDefault(offer.supplierName(), true);
                priced.add(offer.withPricing(pricing(offer, ctx, facts, rulesEnabled ? activeRules : List.of(),
                        plating, agencyMarkups, discountOffers, imported != null)));
            } catch (RuntimeException e) {
                // Legacy "Could Not Fire Rule": the offer is left out.
                log.error("[OfferPricer][price] offer of {} dropped", offer.supplierName(), e);
            }
        }
        return priced;
    }

    record PaxInput(PaxType type, int count, double totalFare, double baseFare) {
    }

    private FlightOffer.Pricing pricing(FlightOffer offer, Context ctx, RuleFacts facts, List<PricingRule> activeRules,
                                        String plating, List<PricingDataRepository.AgencyMarkup> agencyMarkups,
                                        List<PricingDataRepository.DiscountOffer> discountOffers, boolean imported) {
        List<PricingRule> matching = activeRules.stream().filter(rule -> RuleMatcher.matches(rule, facts)).toList();
        int decimals = Math.max(2, ctx.decimalCount());
        // Legacy rounded a multi-city PNR like the other trips.
        boolean multiCity = ctx.query().tripType() == TripType.MULTI_CITY && !imported;

        Map<PaxType, FlightOffer.PaxCharges> perPax = new EnumMap<>(PaxType.class);
        Map<PaxType, Integer> discountRule = new EnumMap<>(PaxType.class);
        double markupSum = 0;
        double discountSum = 0;
        double serviceChargeSum = 0;
        for (FlightOffer.PaxFare fare : offer.paxFares()) {
            if (fare.count() <= 0) {
                continue;
            }
            PaxInput pax = new PaxInput(fare.type(), fare.count(),
                    (fare.base().doubleValue() + fare.taxes().doubleValue()) / fare.count(),
                    fare.base().doubleValue() / fare.count());

            double markup = 0;
            for (PricingRule rule : matching) {
                if (rule.type() == PricingRule.MARKUP) {
                    for (double value : charges(rule, pax, facts.segments(), 0)) {
                        markup += value;
                    }
                }
            }
            double discount = 0;
            double maxDiscount = Double.NEGATIVE_INFINITY;
            Integer maxDiscountRule = null;
            Map<Double, Integer> discountIds = new HashMap<>();
            boolean anyDiscount = false;
            double serviceCharge = 0;
            boolean anyServiceCharge = false;
            for (PricingRule rule : matching) {
                if (rule.type() == PricingRule.DISCOUNT) {
                    for (double value : charges(rule, pax, facts.segments(), markup)) {
                        anyDiscount = true;
                        discount += value;
                        discountIds.put(value, rule.uid());
                        maxDiscount = Math.max(maxDiscount, value);
                    }
                } else if (rule.type() == PricingRule.SERVICE_CHARGE) {
                    for (double value : charges(rule, pax, facts.segments(), markup)) {
                        serviceCharge = anyServiceCharge ? Math.max(serviceCharge, value) : value;
                        anyServiceCharge = true;
                    }
                }
            }
            if (anyDiscount) {
                maxDiscountRule = discountIds.get(maxDiscount);
                discountRule.put(pax.type(), maxDiscountRule);
            } else {
                discount = 0;
            }

            double typeMarkup = ceil(markup, decimals) * pax.count();
            double typeDiscount = ceil(discount, decimals) * pax.count();
            double typeServiceCharge = ceil(serviceCharge, decimals) * pax.count();
            markupSum += typeMarkup;
            discountSum += typeDiscount;
            serviceChargeSum += typeServiceCharge;
            perPax.put(pax.type(), new FlightOffer.PaxCharges(BigDecimal.valueOf(typeMarkup),
                    BigDecimal.valueOf(typeDiscount), BigDecimal.valueOf(typeServiceCharge)));
        }

        double markupPrice = multiCity ? twoDecimals(markupSum) : ceil(markupSum, decimals);
        double serviceChargePrice = multiCity ? twoDecimals(serviceChargeSum) : ceil(serviceChargeSum, decimals);
        double discountPrice = multiCity ? twoDecimals(discountSum) : ceil(discountSum, decimals);
        double netTotal = offer.price().total().doubleValue();
        double sellingPrice = ceil(netTotal + markupPrice + serviceChargePrice, decimals);

        double agencyMarkup = agencyMarkup(netTotal + markupPrice + serviceChargePrice - discountPrice, plating,
                agencyMarkups) * ctx.query().totalPassengers();

        return new FlightOffer.Pricing(perPax, BigDecimal.valueOf(markupPrice), BigDecimal.valueOf(discountPrice),
                BigDecimal.valueOf(serviceChargePrice), BigDecimal.valueOf(sellingPrice),
                BigDecimal.valueOf(agencyMarkup), discountOffer(discountRule, discountOffers));
    }

    /**
     * The amounts one rule adds for one passenger (legacy RHS). A non-segment rule always adds one value (0 when the
     * passenger type has no amount); a per-segment rule adds one per row whose segment count matches.
     *
     * @param markup this passenger's markup, added to the fare for discount and service-charge percentages
     */
    static List<Double> charges(PricingRule rule, PaxInput pax, int segments, double markup) {
        List<Double> values = new ArrayList<>();
        if (!rule.bySegment()) {
            PricingRule.PaxCharge charge = chargeOf(pax.type(), rule.adult(), rule.child(), rule.infant());
            values.add(charge.amountType() == null ? 0 : amount(charge, pax, rule.type() == PricingRule.MARKUP ? 0 : markup));
            return values;
        }
        for (PricingRule.SegmentCharge row : rule.segmentCharges()) {
            if (row.segments() == segments) {
                PricingRule.PaxCharge charge = chargeOf(pax.type(), row.adult(), row.child(), row.infant());
                values.add(amount(charge, pax, rule.type() == PricingRule.MARKUP ? 0 : markup));
            }
        }
        return values;
    }

    private static PricingRule.PaxCharge chargeOf(PaxType type, PricingRule.PaxCharge adult,
                                                  PricingRule.PaxCharge child, PricingRule.PaxCharge infant) {
        return switch (type) {
            case ADT -> adult;
            case CHD -> child;
            case INF -> infant;
        };
    }

    /** Percentage (type 0) of the chosen fare (+ markup), else the fixed value. */
    private static double amount(PricingRule.PaxCharge charge, PaxInput pax, double markup) {
        double value = charge.value() == null ? 0 : charge.value().doubleValue();
        if (charge.amountType() != null && charge.amountType() == 0) {
            double basis = switch (charge.fareType() == null ? -1 : charge.fareType()) {
                case 0 -> pax.totalFare();
                case 1 -> pax.baseFare();
                case 2 -> 0; // legacy baseFareYtyp was never set
                default -> Double.NaN;
            };
            return Double.isNaN(basis) ? 0 : (basis + markup) * value / 100;
        }
        return value;
    }

    /** First markup row for the plating carrier with a usable value (legacy {@code settingAgencyMarkup}). */
    static double agencyMarkup(double sellingPrice, String plating,
                               List<PricingDataRepository.AgencyMarkup> markups) {
        for (PricingDataRepository.AgencyMarkup row : markups) {
            if (row.airlineCode() == null || !row.airlineCode().trim().equalsIgnoreCase(plating.trim())
                    || row.value() == null || sellingPrice <= 0) {
                continue;
            }
            if (row.markupType() != null && row.markupType() == 1) {
                return sellingPrice * row.value().doubleValue() / 100;
            }
            if (row.markupType() != null && row.markupType() == 0) {
                return row.value().doubleValue();
            }
        }
        return 0;
    }

    /** Legacy matched the adult (also for the child check) and infant largest-discount rule ids. */
    private static FlightOffer.DiscountOffer discountOffer(Map<PaxType, Integer> discountRule,
                                                           List<PricingDataRepository.DiscountOffer> offers) {
        Integer adult = discountRule.get(PaxType.ADT);
        Integer infant = discountRule.get(PaxType.INF);
        for (PricingDataRepository.DiscountOffer offer : offers) {
            if (offer.discountId() == null) {
                continue;
            }
            if (offer.discountId().equals(adult) || offer.discountId().equals(infant)) {
                return new FlightOffer.DiscountOffer(offer.offerId(), offer.imagePath(), offer.description());
            }
        }
        return null;
    }

    /** Legacy {@code processRulesFlightBean} (one way, multi-city) and its round-trip version. */
    private static RuleFacts facts(FlightOffer offer, Context ctx, String plating, PricingDataRepository.Airline airline,
                                   Map<String, PricingDataRepository.Airport> airports,
                                   PricingDataRepository.Airport searchOrigin,
                                   PricingDataRepository.Airport searchDestination) {
        FlightSearchQuery query = ctx.query();
        boolean roundTrip = query.tripType() == TripType.ROUND_TRIP;
        List<FlightOffer.Segment> all = new ArrayList<>();
        offer.journeys().forEach(j -> all.addAll(j.segments()));
        FlightOffer.Journey onward = offer.journeys().getFirst();
        FlightOffer.Segment firstSegment = all.getFirst();
        FlightOffer.Segment lastOfOnward = onward.segments().getLast();
        FlightOffer.Segment lastOverall = all.getLast();
        FlightOffer.Segment endOfRoute = query.tripType() == TripType.MULTI_CITY ? lastOverall : lastOfOnward;

        Map<String, Object> f = new HashMap<>();
        f.put("excludeMultiCarrier", offer.multiCarrier() ? "Yes" : "");
        f.put("baseFare", offer.price().base().doubleValue());
        f.put("airlineName", airline == null ? null : airline.name());
        f.put("airlineCode", plating);
        int airlineType = airline == null ? 0 : airline.type();
        f.put("airlineType", airlineType == 1 ? List.of("GDS") : airlineType == 0 ? List.of("LCC") : List.of("GDS", "LCC"));
        f.put("flightNo", all.stream().map(s -> parseFlightNumber(s.marketingFlightNumber()))
                .filter(java.util.Objects::nonNull).toList());
        f.put("cabinClass", cabinClass(onward.cabinClass()));
        f.put("dealCode", null);
        if (ctx.bookingFrom() != null) {
            f.put("branchBooking", ctx.bookingFrom() != 1 ? "Yes" : "No");
        }
        f.put("itFares", itFares(offer, roundTrip) ? "Yes" : "No");
        f.put("importPnr", "No");
        f.put("crossSellingPath", "No");
        String originCountry = searchOrigin == null ? null : searchOrigin.countryName();
        String destinationCountry = searchDestination == null ? null : searchDestination.countryName();
        f.put("originCountry", originCountry);
        f.put("destinationCountry", destinationCountry);
        f.put("journeyType", originCountry != null && destinationCountry != null
                ? List.of(originCountry.equalsIgnoreCase(destinationCountry) ? "Domestic" : "International")
                : List.of("Domestic", "International"));
        f.put("originCity", cityOf(airports, firstSegment.origin()));
        f.put("destinationCity", cityOf(airports, endOfRoute.destination()));
        f.put("originAirport", firstSegment.origin());
        f.put("destinationAirport", endOfRoute.destination());
        f.put("noOfPaxAdult", query.adults());
        f.put("noOfPaxChild", query.children());
        f.put("noOfPaxInfant", query.infants());
        f.put("tripType", query.tripType().label());
        f.put("supplier", offer.supplierName());
        LocalDate start = firstSegment.departure().toLocalDate();
        LocalDate end = (roundTrip ? lastOverall : endOfRoute).arrival().toLocalDate();
        f.put("travelStartDate", start);
        f.put("travelEndDate", end);
        f.put("blackoutOutboundDateList", days(start, lastOfOnward.arrival().toLocalDate()));
        f.put("blackoutInboundDateList", roundTrip && offer.journeys().size() > 1
                ? days(offer.journeys().getLast().segments().getFirst().departure().toLocalDate(), end) : List.of());
        f.put("noOfDays", (int) ChronoUnit.DAYS.between(start, end) + 1);
        f.put("validDays", start.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        f.put("pcc", ctx.credentialNames().get(offer.credentialId()));
        f.put("nationality", "");
        f.put("rbd", String.join(",", all.stream().map(s -> s.fare().rbd()).toList()));
        f.put("bookingStartDate", ctx.today());
        f.put("bookingEndDate", ctx.today());
        String supplierCurrency = offer.price().supplierCurrency();
        f.put("forEx", ctx.agencyCurrency() != null && supplierCurrency != null
                && !ctx.agencyCurrency().equalsIgnoreCase(supplierCurrency) ? "Yes" : "No");
        f.put("fareBasisCode", List.of());
        f.put("flightType", all.size() > 1 ? "TRANSIT" : "DIRECT");
        return new RuleFacts(ctx.countryId(), String.valueOf(ctx.agencyGroupId()), ctx.branchId(), ctx.today(),
                all.size(), f);
    }

    private static Map<String, Object> importAttributes(FlightOffer offer, ImportFacts imported,
                                                        Map<String, PricingDataRepository.Airport> airports) {
        Map<String, Object> f = new HashMap<>();
        f.put("importPnr", "Yes");
        f.put("tripType", imported.tripType());
        f.put("nationality", imported.nationality());
        f.put("fareBasisCode", imported.fareBases());
        f.put("dealCode", imported.dealCode());
        if (imported.negotiated()) {
            f.put("itFares", "Yes");
        }
        Set<Integer> countries = new HashSet<>();
        List<String> blackout = new ArrayList<>();
        for (FlightOffer.Journey journey : offer.journeys()) {
            journey.segments().forEach(s -> {
                countries.add(airports.get(s.origin()).countryId());
                countries.add(airports.get(s.destination()).countryId());
            });
            blackout.addAll(days(journey.segments().getFirst().departure().toLocalDate(),
                    journey.segments().getLast().arrival().toLocalDate()));
        }
        f.put("journeyType", countries.contains(null) ? List.of("Domestic", "International")
                : List.of(countries.size() == 1 ? "Domestic" : "International"));
        f.put("blackoutOutboundDateList", blackout);
        f.put("noOfDays", blackout.size());
        return f;
    }

    /** Legacy {@code itFares}: Private Fare (or GDS negotiated types, which NDC offers do not carry). */
    private static boolean itFares(FlightOffer offer, boolean roundTrip) {
        List<FlightOffer.Journey> journeys = roundTrip ? offer.journeys() : List.of(offer.journeys().getFirst());
        return journeys.stream().map(j -> j.fare().fareType()).anyMatch(type -> type != null
                && (type.equalsIgnoreCase("Private Fare") || type.equalsIgnoreCase("RA")
                || type.equalsIgnoreCase("RV") || type.equalsIgnoreCase("Negotiated Fare")));
    }

    private static String cabinClass(String cabin) {
        if (cabin == null) {
            return "";
        }
        String upper = cabin.toUpperCase(Locale.ROOT);
        if (upper.contains("PREMIUM")) {
            return "PREMIUM ECONOMY";
        }
        return upper.contains("FIRST") ? "FIRST CLASS" : upper;
    }

    private static Integer parseFlightNumber(String number) {
        if (number == null) {
            return null;
        }
        String digits = number.replaceAll("\\D", "");
        try {
            return digits.isEmpty() ? null : Integer.valueOf(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<String> days(LocalDate from, LocalDate to) {
        List<String> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            days.add(day.toString());
        }
        return days;
    }

    private static String cityOf(Map<String, PricingDataRepository.Airport> airports, String code) {
        PricingDataRepository.Airport airport = airports.get(code);
        return airport == null ? null : airport.cityName();
    }

    private static boolean hasUnknownAirport(FlightOffer offer, Map<String, PricingDataRepository.Airport> airports) {
        return offer.journeys().stream().flatMap(j -> j.segments().stream())
                .anyMatch(s -> !airports.containsKey(s.origin()) || !airports.containsKey(s.destination()));
    }

    /** Legacy {@code getFlightCarrier}: plating carrier, else the marketing carrier. */
    private static String plating(FlightOffer offer) {
        String plating = offer.journeys().getFirst().platingCarrier();
        if (plating != null && !plating.isEmpty()) {
            return plating;
        }
        return offer.journeys().getFirst().segments().getLast().marketingCarrier();
    }

    private static String upper(String code) {
        return code == null ? "" : code.toUpperCase(Locale.ROOT);
    }

    /** Legacy {@code getDecimalCeilValue}: {@code Math.ceil(x * 10^d) / 10^d}. */
    static double ceil(double amount, int decimals) {
        double multiplier = Math.pow(10, decimals);
        return Math.ceil(amount * multiplier) / multiplier;
    }

    /** Legacy multi-city {@code DecimalFormat("#.00")}: HALF_EVEN to two decimals. */
    static double twoDecimals(double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_EVEN).doubleValue();
    }
}
