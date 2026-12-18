package com.odeysys.portal.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.offer.AirportType;
import com.odeysys.common.flight.offer.BaggageDetailsType;
import com.odeysys.common.flight.offer.CarrierType;
import com.odeysys.common.flight.offer.DiscountOffer;
import com.odeysys.common.flight.offer.JourneyType;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OfferProperties;
import com.odeysys.common.flight.offer.OfferType;
import com.odeysys.common.flight.offer.OffersResponse;
import com.odeysys.common.flight.offer.PassengerFareBreakdown;
import com.odeysys.common.flight.offer.PriceClassType;
import com.odeysys.common.flight.offer.PriceDetailsType;
import com.odeysys.common.flight.offer.SegmentDetailsType;
import com.odeysys.common.flight.offer.SegmentType;
import com.odeysys.common.flight.offer.TaxType;
import com.odeysys.portal.flight.dto.AirlineOffers;
import com.odeysys.portal.flight.dto.GroupedJourneys;
import com.odeysys.portal.flight.dto.GroupedOffers;
import com.odeysys.portal.flight.dto.SearchContext;
import com.odeysys.portal.flight.dto.SearchResponse;
import com.odeysys.portal.flight.repository.FlightLookupRepository.AirportName;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the legacy search response from offers (port of {@code FlightSearchResponseMapper},
 * {@code FlightOptionToResponseDtoMapper} and the {@code grouping} package). Segments, journeys, price classes and
 * baggage are shared by reference ids that are the Base64url SHA-256 of their JSON, as legacy {@code HashUtils}.
 * Prices carry no markup, discount or service charge yet: the pricing stage is not ported (see README).
 */
@Component
@RequiredArgsConstructor
public class SearchResponseMapper {

    static final String PROJECT_NAME_ONE_WAY = "Wonder Travel";
    static final String PROJECT_NAME_ROUND_TRIP = "Wonder Travel Fare";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final JsonMapper jsonMapper;
    private final FlightLookupService lookups;

    /** @param roundUpStatus legacy session {@code roundUpStatus}; @param decimalCount currency decimal count */
    public SearchResponse map(Map<String, FlightOffer> offers, TripType tripType,
                                               int roundUpStatus, int decimalCount) {
        return map(offers, tripType, roundUpStatus, decimalCount, null);
    }

    /** @param sponsoredOfferId the offer whose {@code properties.sponsored} is true, or null */
    public SearchResponse map(Map<String, FlightOffer> offers, TripType tripType, int roundUpStatus,
                              int decimalCount, String sponsoredOfferId) {
        return map(offers, tripType, roundUpStatus, decimalCount, sponsoredOfferId, BigDecimal.ZERO);
    }

    /** @param agentMarkup the agent's on-the-fly markup of the offers (fare confirmation), 0 in search */
    private SearchResponse map(Map<String, FlightOffer> offers, TripType tripType, int roundUpStatus,
                               int decimalCount, String sponsoredOfferId, BigDecimal agentMarkup) {
        Names names = names(offers.values());
        Map<String, SegmentType> segments = new LinkedHashMap<>();
        Map<String, JourneyType> journeys = new LinkedHashMap<>();
        Map<String, PriceClassType> priceClasses = new LinkedHashMap<>();
        Map<String, BaggageDetailsType> baggage = new LinkedHashMap<>();
        Map<String, OfferType> mapped = new LinkedHashMap<>();
        Rounding rounding = new Rounding(roundUpStatus, decimalCount);

        for (Map.Entry<String, FlightOffer> entry : offers.entrySet()) {
            FlightOffer offer = entry.getValue();
            List<String> journeyIds = new ArrayList<>();
            List<List<String>> segmentIdsByJourney = new ArrayList<>();
            for (FlightOffer.Journey journey : offer.journeys()) {
                List<String> segmentIds = new ArrayList<>();
                for (FlightOffer.Segment segment : journey.segments()) {
                    SegmentType dto = segment(segment, journey, names);
                    String id = hash(dto);
                    segments.putIfAbsent(id, dto);
                    segmentIds.add(id);
                }
                JourneyType journeyDto = new JourneyType(journey.origin(), journey.destination(),
                        journey.numberOfStops(), segmentIds, journey.cabinClass());
                String journeyId = hash(journeyDto);
                journeys.putIfAbsent(journeyId, journeyDto);
                journeyIds.add(journeyId);
                segmentIdsByJourney.add(segmentIds);
            }

            List<PassengerFareBreakdown> breakdowns = new ArrayList<>();
            int totalPax = offer.paxFares().stream().mapToInt(FlightOffer.PaxFare::count).sum();
            for (FlightOffer.PaxFare paxFare : offer.paxFares()) {
                List<SegmentDetailsType> details = new ArrayList<>();
                for (int j = 0; j < offer.journeys().size(); j++) {
                    FlightOffer.Journey journey = offer.journeys().get(j);
                    for (int s = 0; s < journey.segments().size(); s++) {
                        FlightOffer.Segment segment = journey.segments().get(s);
                        PriceClassType priceClass = new PriceClassType(journey.fare().priceClassName(),
                                journey.fare().fareType(), segment.fare().serviceClass(),
                                journey.fare().rulesAndPenalties());
                        String priceClassId = hash(priceClass);
                        priceClasses.putIfAbsent(priceClassId, priceClass);
                        BaggageDetailsType bag = baggage(journey.fare().baggageOf(paxFare.type()));
                        String baggageId = hash(bag);
                        baggage.putIfAbsent(baggageId, bag);
                        details.add(new SegmentDetailsType(segmentIdsByJourney.get(j).get(s), priceClassId,
                                baggageId, segment.fare().cabinCode(), segment.fare().rbd()));
                    }
                }
                String currency = offer.price().currency();
                // Legacy PaxPriceCalculation: base + type markup + the passengers' share of the agency markup.
                FlightOffer.PaxCharges charges = pricing(offer).of(paxFare.type());
                double agencyShare = totalPax == 0 ? 0
                        : pricing(offer).agencyMarkup().doubleValue() / totalPax * paxFare.count();
                double agentShare = totalPax == 0 ? 0 : agentMarkup.doubleValue() / totalPax * paxFare.count();
                BigDecimal paxBase = BigDecimal.valueOf(paxFare.base().doubleValue() + charges.markup().doubleValue()
                        + agencyShare + agentShare);
                breakdowns.add(new PassengerFareBreakdown(paxFare.type().name(), paxFare.count(),
                        rounding.plain(paxFare.taxes(), currency), rounding.plain(paxBase, currency),
                        rounding.plain(paxBase.subtract(charges.discount()), currency),
                        rounding.plain(charges.discount(), currency),
                        rounding.plain(charges.serviceCharge(), currency), penalty(offer.changeFee(), "ChangeFee"),
                        penalty(offer.cancelFee(), "CancelFee"), details));
            }

            OfferType offerDto = new OfferType(journeyIds, breakdowns, priceDetails(offer, rounding, agentMarkup),
                    properties(offer, entry.getKey().equals(sponsoredOfferId)));
            mapped.put(entry.getKey(), offerDto);
        }

        OffersResponse searchOffers = new OffersResponse(segments, journeys, priceClasses, baggage, mapped,
                tripType.label());
        Map<String, Object> grouped = OfferGrouping.group(offers, mapped, journeys, segments, tripType);
        return new SearchResponse(searchOffers, grouped, OfferGrouping.bestPrice(mapped, journeys,
                segments, offers),
                new SearchContext(null,
                        tripType == TripType.ONE_WAY ? PROJECT_NAME_ONE_WAY : PROJECT_NAME_ROUND_TRIP, null),
                decimalCount == 0);
    }

    /**
     * Legacy {@code OfferPriceCalculation}: base includes the rule markup and the agency markup; the offer total is
     * selling price + agency markup - discount. The agent's on-the-fly markup is 0 in search.
     */
    /** Offers only (no grouping), for branded fares. */
    public OffersResponse mapOffers(Map<String, FlightOffer> offers, TripType tripType, int roundUpStatus,
                                    int decimalCount) {
        return map(offers, tripType, roundUpStatus, decimalCount).searchOffers();
    }

    /**
     * Offers only, with the agent's on-the-fly markup in the base, the totals and {@code onFlyMarkupAmount} (legacy
     * {@code OfferPriceCalculation} / {@code PaxPriceCalculation}), for fare confirmation.
     */
    public OffersResponse mapOffers(Map<String, FlightOffer> offers, TripType tripType, int roundUpStatus,
                                    int decimalCount, BigDecimal agentMarkup) {
        return map(offers, tripType, roundUpStatus, decimalCount, null, agentMarkup).searchOffers();
    }

    private PriceDetailsType priceDetails(FlightOffer offer, Rounding rounding, BigDecimal agentMarkup) {
        FlightOffer.Price price = offer.price();
        FlightOffer.Pricing pricing = pricing(offer);
        String currency = price.currency();
        BigDecimal base = BigDecimal.valueOf(price.base().doubleValue() + pricing.markup().doubleValue()
                + pricing.agencyMarkup().doubleValue() + agentMarkup.doubleValue());
        BigDecimal withoutRules = price.taxes().add(base);
        BigDecimal total = agentMarkup.signum() == 0 ? offer.sellingTotal() : offer.sellingTotal().add(agentMarkup);
        FlightOffer.DiscountOffer discountOffer = pricing.offer();
        return new PriceDetailsType(
                rounding.plain(price.taxes(), currency),
                rounding.plain(base, currency),
                rounding.plain(pricing.discount(), currency),
                rounding.plain(pricing.serviceCharge(), currency),
                rounding.plain(withoutRules, currency),
                rounding.plain(withoutRules.subtract(pricing.discount()), currency),
                rounding.plain(withoutRules.add(pricing.serviceCharge()), currency),
                null,
                rounding.offer(total, currency),
                rounding.ceilToUnit(total, currency),
                rounding.plain(agentMarkup, currency),
                discountOffer == null ? null : new DiscountOffer(discountOffer.id(),
                        discountOffer.imagePath(), discountOffer.description()),
                null);
    }

    private static final FlightOffer.Pricing NO_PRICING = new FlightOffer.Pricing(Map.of(), BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null);

    private static FlightOffer.Pricing pricing(FlightOffer offer) {
        return offer.pricing() == null ? NO_PRICING : offer.pricing();
    }

    /** Legacy {@code FlightOptionPopulator}: refundable from the credential display name. */
    private static OfferProperties properties(FlightOffer offer, boolean sponsored) {
        boolean refundable = false;
        if (offer.refundableInfo() != null) {
            String text = offer.refundableInfo().toLowerCase(Locale.ROOT);
            refundable = !(text.contains("non_refundable") || text.contains("non-refundable"))
                    && text.contains("refundable");
        }
        // withBaggage: legacy FlightOption.baggageAllowed was never set for NDC offers, so it was always false.
        return new OfferProperties(offer.supplierName(), offer.refundableInfo(), offer.multiCarrier(), false, null,
                refundable, false, offer.supplierType(), sponsored);
    }

    private static TaxType penalty(FlightOffer.Penalty penalty, String code) {
        if (penalty == null) {
            return null;
        }
        // Legacy MoneyDto.setAmount(double): BigDecimal.valueOf, e.g. 100.0
        return new TaxType(penalty.percent() ? code + "%" : code,
                new Money(BigDecimal.valueOf(penalty.amount().doubleValue()), penalty.currency()));
    }

    /** Legacy: an empty carry-on becomes null, an empty check-in stays "". */
    private static BaggageDetailsType baggage(FlightOffer.Baggage bag) {
        String carryOn = bag.carryOn() == null || bag.carryOn().isEmpty() ? null : bag.carryOn();
        return new BaggageDetailsType(carryOn, bag.checkIn() == null ? "" : bag.checkIn());
    }

    private static SegmentType segment(FlightOffer.Segment segment, FlightOffer.Journey journey, Names names) {
        return new SegmentType(
                airport(segment.origin(), names), airport(segment.destination(), names),
                segment.departure().format(DATE_TIME), segment.arrival().format(DATE_TIME),
                segment.departureTerminal(), segment.arrivalTerminal(), segment.flightMinutes(),
                new CarrierType(segment.operatingCarrier(), names.airline(segment.operatingCarrier()), null),
                new CarrierType(segment.marketingCarrier(), names.airline(segment.marketingCarrier()),
                        segment.marketingFlightNumber()),
                new CarrierType(journey.platingCarrier(), names.airline(journey.platingCarrier()), null),
                segment.equipment(), 0);
    }

    private static AirportType airport(String code, Names names) {
        AirportName name = names.airports().get(code);
        return new AirportType(code, name == null ? null : name.airportName(), name == null ? null : name.cityName(),
                null);
    }

    private record Names(Map<String, AirportName> airports, Map<String, String> airlines) {
        String airline(String code) {
            return code == null ? null : airlines.getOrDefault(code, code);
        }
    }

    private Names names(Iterable<FlightOffer> offers) {
        Set<String> airports = new HashSet<>();
        Set<String> airlines = new HashSet<>();
        for (FlightOffer offer : offers) {
            for (FlightOffer.Journey journey : offer.journeys()) {
                addIfPresent(airlines, journey.platingCarrier());
                for (FlightOffer.Segment segment : journey.segments()) {
                    addIfPresent(airports, segment.origin());
                    addIfPresent(airports, segment.destination());
                    addIfPresent(airlines, segment.marketingCarrier());
                    addIfPresent(airlines, segment.operatingCarrier());
                }
            }
        }
        return new Names(lookups.airportNames(airports), lookups.airlineNames(airlines));
    }

    private static void addIfPresent(Set<String> set, String value) {
        if (value != null && !value.isBlank()) {
            set.add(value);
        }
    }

    private String hash(Object dto) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(jsonMapper.writeValueAsString(dto).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Legacy {@code FlightPricesUtil.createMoneyDto / roundUpPrice}. */
    record Rounding(int roundUpStatus, int decimalCount) {
        /** Amounts other than the offer total: HALF_UP to max(2, decimals). */
        Money plain(BigDecimal amount, String currency) {
            return new Money(amount.setScale(Math.max(2, decimalCount), RoundingMode.HALF_UP), currency);
        }

        /** Offer total: up to a whole unit when the agency rounds up, else HALF_UP to the currency decimals. */
        Money offer(BigDecimal amount, String currency) {
            return roundUpStatus == 0 ? ceilToUnit(amount, currency)
                    : new Money(amount.setScale(decimalCount, RoundingMode.HALF_UP), currency);
        }

        Money ceilToUnit(BigDecimal amount, String currency) {
            return new Money(amount.setScale(0, RoundingMode.CEILING), currency);
        }
    }

    /** Port of legacy {@code OfferGrouper}, {@code JourneyGrouper} and {@code BestPriceGrouper}. */
    static final class OfferGrouping {

        private OfferGrouping() {
        }

        record Info(String offerId, int pccId, long durationMinutes, boolean multiCarrier, String platingCarrier,
                    BigDecimal totalPrice, String segmentsCarriers) {
        }

        /**
         * Legacy {@code OfferGroupKey}: equal price and PCC, then plating carrier (single carrier) or all segment
         * carriers (multi-carrier), decided by the key that asks: deliberately asymmetric, as in legacy.
         */
        static final class GroupKey {
            private final Info info;

            GroupKey(Info info) {
                this.info = info;
            }

            @Override
            public boolean equals(Object o) {
                if (this == o) {
                    return true;
                }
                if (!(o instanceof GroupKey other)) {
                    return false;
                }
                if (info.totalPrice().compareTo(other.info.totalPrice()) != 0 || info.pccId() != other.info.pccId()) {
                    return false;
                }
                return info.multiCarrier()
                        ? java.util.Objects.equals(info.segmentsCarriers(), other.info.segmentsCarriers())
                        : java.util.Objects.equals(info.platingCarrier(), other.info.platingCarrier());
            }

            @Override
            public int hashCode() {
                return info.totalPrice().stripTrailingZeros().hashCode() + Integer.hashCode(info.pccId());
            }
        }

        static Map<String, Object> group(Map<String, FlightOffer> offers, Map<String, OfferType> mapped,
                                         Map<String, JourneyType> journeys, Map<String, SegmentType> segments,
                                         TripType tripType) {
            if (tripType == TripType.MULTI_CITY) {
                // Legacy: not implemented yet for multi-city, every offer with a null group.
                Map<String, Object> result = new LinkedHashMap<>();
                mapped.keySet().forEach(id -> result.put(id, null));
                return result;
            }
            Map<String, List<String>> groups = groupOffers(offers, mapped);
            Map<String, Object> result = new LinkedHashMap<>();
            if (tripType == TripType.ONE_WAY) {
                groups.forEach((parent, alternatives) -> result.put(parent,
                        new GroupedOffers(alternatives)));
                return result;
            }
            groups.forEach((parent, alternatives) -> result.put(parent, alternatives.isEmpty() ? null
                    : journeyGroups(alternatives, mapped, journeys, segments)));
            return result;
        }

        private static Map<String, List<String>> groupOffers(Map<String, FlightOffer> offers,
                                                             Map<String, OfferType> mapped) {
            Map<String, Info> infos = new LinkedHashMap<>();
            offers.forEach((id, offer) -> infos.put(id, info(id, offer, mapped.get(id))));
            Map<GroupKey, String> parents = new java.util.HashMap<>();
            Map<String, List<String>> groups = new LinkedHashMap<>();
            for (Info info : infos.values()) {
                GroupKey key = new GroupKey(info);
                String parentId = parents.get(key);
                if (parentId == null) {
                    parents.put(key, info.offerId());
                    groups.putIfAbsent(info.offerId(), new ArrayList<>());
                    continue;
                }
                Info parent = infos.get(parentId);
                List<String> parentGroup = groups.get(parentId);
                // Legacy: the shorter offer becomes primary only once the group already has alternatives.
                if (info.durationMinutes() < parent.durationMinutes() && parentGroup != null && !parentGroup.isEmpty()) {
                    List<String> alternatives = new ArrayList<>();
                    alternatives.add(parentId);
                    alternatives.addAll(parentGroup);
                    groups.remove(parentId);
                    groups.put(info.offerId(), alternatives);
                    parents.put(new GroupKey(info), info.offerId());
                } else {
                    groups.computeIfAbsent(parentId, k -> new ArrayList<>()).add(info.offerId());
                }
            }
            return groups;
        }

        private static Info info(String offerId, FlightOffer offer, OfferType dto) {
            StringBuilder carriers = new StringBuilder();
            String plating = null;
            long duration = 0;
            for (FlightOffer.Journey journey : offer.journeys()) {
                if (plating == null) {
                    plating = journey.platingCarrier();
                }
                LocalDateTime previousArrival = null;
                for (FlightOffer.Segment segment : journey.segments()) {
                    carriers.append(segment.marketingCarrier()).append('|');
                    duration += segment.flightMinutes();
                    if (previousArrival != null) {
                        duration += Math.max(0, Duration.between(previousArrival, segment.departure()).toMinutes());
                    }
                    previousArrival = segment.arrival();
                }
            }
            return new Info(offerId, offer.credentialId(), duration, offer.multiCarrier(), plating,
                    dto.priceDetails().totalOfferAmount().amount(), carriers.toString());
        }

        /** Legacy {@code JourneyGrouper}: alternatives split by onward and by return flights. */
        private static GroupedJourneys journeyGroups(List<String> alternatives,
                                                                      Map<String, OfferType> mapped,
                                                                      Map<String, JourneyType> journeys,
                                                                      Map<String, SegmentType> segments) {
            Map<String, String> onwardIds = new LinkedHashMap<>();
            Map<String, String> returnIds = new LinkedHashMap<>();
            Map<String, List<String>> onward = new LinkedHashMap<>();
            Map<String, List<String>> back = new LinkedHashMap<>();
            for (String offerId : alternatives) {
                List<String> refs = new ArrayList<>(mapped.get(offerId).journeyReferenceIds());
                if (refs.size() >= 2) {
                    addJourney(refs.get(0), offerId, onwardIds, onward, journeys, segments);
                    addJourney(refs.get(1), offerId, returnIds, back, journeys, segments);
                }
            }
            Map<String, List<String>> onwardJourneys = new LinkedHashMap<>();
            Map<String, List<String>> returnJourneys = new LinkedHashMap<>();
            onward.forEach((signature, ids) -> onwardJourneys.put(onwardIds.get(signature), ids));
            back.forEach((signature, ids) -> returnJourneys.put(returnIds.get(signature), ids));
            return new GroupedJourneys(onwardJourneys, returnJourneys);
        }

        private static void addJourney(String journeyId, String offerId, Map<String, String> signatureToJourney,
                                       Map<String, List<String>> groups, Map<String, JourneyType> journeys,
                                       Map<String, SegmentType> segments) {
            JourneyType journey = journeys.get(journeyId);
            if (journey == null) {
                return;
            }
            StringBuilder signature = new StringBuilder();
            for (String segmentId : journey.segmentReferenceIds()) {
                SegmentType segment = segments.get(segmentId);
                if (segment != null) {
                    if (!signature.isEmpty()) {
                        signature.append('|');
                    }
                    signature.append(segment.marketingCarrier().code()).append('-')
                            .append(segment.marketingCarrier().flightNumber());
                }
            }
            if (signature.isEmpty()) {
                return;
            }
            signatureToJourney.putIfAbsent(signature.toString(), journeyId);
            groups.computeIfAbsent(signature.toString(), k -> new ArrayList<>()).add(offerId);
        }

        /**
         * Legacy {@code BestPriceGrouper}: offers by departure time bucket of their first segment, then by plating
         * carrier ({@code multiple} for multi-carrier offers); every bucket is present.
         */
        static Map<String, Map<String, AirlineOffers>> bestPrice(
                Map<String, OfferType> mapped, Map<String, JourneyType> journeys, Map<String, SegmentType> segments,
                Map<String, FlightOffer> offers) {
            Map<String, Map<String, AirlineOffers>> result = new LinkedHashMap<>();
            for (String bucket : List.of("00:00-05:59", "06:00-11:59", "12:00-17:59", "18:00-23:59")) {
                result.put(bucket, new LinkedHashMap<>());
            }
            for (Map.Entry<String, OfferType> entry : mapped.entrySet()) {
                JourneyType journey = journeys.get(entry.getValue().journeyReferenceIds().iterator().next());
                SegmentType segment = segments.get(journey.segmentReferenceIds().iterator().next());
                if (segment == null || segment.departureDateTime() == null) {
                    continue;
                }
                boolean multi = offers.get(entry.getKey()).multiCarrier();
                String airlineKey = multi ? "multiple" : segment.platingCarrier().code();
                String airlineName = multi ? "Multiple Airlines" : segment.platingCarrier().name();
                String bucket = bucket(LocalDateTime.parse(segment.departureDateTime()).toLocalTime());
                Map<String, AirlineOffers> byAirline = result.get(bucket);
                AirlineOffers existing = byAirline.get(airlineKey);
                if (existing == null) {
                    List<String> ids = new ArrayList<>();
                    ids.add(entry.getKey());
                    byAirline.put(airlineKey, new AirlineOffers(airlineName, ids));
                } else {
                    existing.offers().add(entry.getKey());
                }
            }
            return result;
        }

        private static String bucket(LocalTime time) {
            if (time.isBefore(LocalTime.of(6, 0))) {
                return "00:00-05:59";
            }
            if (time.isBefore(LocalTime.of(12, 0))) {
                return "06:00-11:59";
            }
            if (time.isBefore(LocalTime.of(18, 0))) {
                return "12:00-17:59";
            }
            return "18:00-23:59";
        }
    }
}
