package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.model.FlightOffer.Baggage;
import com.odeysys.common.flight.model.FlightOffer.Journey;
import com.odeysys.common.flight.model.FlightOffer.JourneyFare;
import com.odeysys.common.flight.model.FlightOffer.PaxFare;
import com.odeysys.common.flight.model.FlightOffer.Penalty;
import com.odeysys.common.flight.model.FlightOffer.Price;
import com.odeysys.common.flight.model.FlightOffer.Segment;
import com.odeysys.common.flight.model.FlightOffer.SegmentFare;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Maps one NDC integration service offer to a {@link FlightOffer}, keeping what legacy {@code OffersMapper} /
 * {@code FlightOptionsMapper} produced for the search page. Amounts are converted with {@code rate}; change and cancel
 * fees stay in the supplier currency, as in legacy.
 */
final class NdcOfferMapper {

    private static final Map<String, String> CABIN_NAMES = cabinNames();
    /** Legacy {@code PriceClassType.FareDescriptions}: name, display name, priority. */
    private static final Map<String, String[]> FARE_DESCRIPTIONS = Map.of(
            "None", new String[]{"", "0"},
            "PublicFare", new String[]{"Published Fare", "1"},
            "PrivateFare", new String[]{"Private Fare", "2"},
            "NegoFare", new String[]{"Nego Fare", "3"},
            "CorporateFare", new String[]{"Corporate Fare", "4"});

    private NdcOfferMapper() {
    }

    record Context(SupplierAccount account, String serviceSupplier, String market, FlightSearchQuery query,
                   String agencyCurrency, BigDecimal rate, String connectorName, boolean lcc) {
    }

    /** @return empty when the offer has no price or a journey cannot be built (legacy dropped such offers) */
    static Optional<FlightOffer> map(NdcSearchApi.SearchResponse response, NdcSearchApi.Offer offer, Context ctx) {
        if (offer.priceDetails() == null || offer.priceDetails().totalAmount() == null
                || offer.offerJourneys() == null || offer.offerJourneys().isEmpty()) {
            return Optional.empty();
        }
        List<String> journeyIds = selectJourneys(offer.offerJourneys(), ctx.query().tripType());
        Map<PaxType, Map<String, NdcSearchApi.SegmentDetail>> details = segmentDetailsByPax(offer);
        Map<String, NdcSearchApi.SegmentDetail> adultDetails = details.getOrDefault(PaxType.ADT, Map.of());

        List<String> rules = rulesAndPenalties(response, adultDetails);
        List<Journey> journeys = new ArrayList<>();
        for (String journeyId : journeyIds) {
            NdcSearchApi.Journey journey = response.journeys() == null ? null : response.journeys().get(journeyId);
            if (journey == null || journey.segmentRefIds() == null || journey.segmentRefIds().isEmpty()) {
                return Optional.empty();
            }
            Journey mapped = mapJourney(response, journey, details, adultDetails, rules);
            if (mapped == null) {
                return Optional.empty();
            }
            journeys.add(mapped);
        }

        NdcSearchApi.PriceDetails price = offer.priceDetails();
        String supplierCurrency = price.totalAmount().currency();
        Price offerPrice = new Price(convert(price.totalBaseAmount(), ctx.rate()),
                convert(price.totalTaxAmount(), ctx.rate()), convert(price.totalAmount(), ctx.rate()),
                ctx.agencyCurrency(), amount(price.totalAmount()), supplierCurrency, ctx.rate());

        List<PaxFare> paxFares = new ArrayList<>();
        for (PaxType type : PaxType.values()) {
            int count = ctx.query().count(type);
            if (count <= 0) {
                continue;
            }
            NdcSearchApi.PaxBreakdown breakdown = breakdown(offer, type);
            BigDecimal factor = BigDecimal.valueOf(count).multiply(ctx.rate());
            paxFares.add(new PaxFare(type, count,
                    breakdown == null ? BigDecimal.ZERO : amount(breakdown.paxBaseAmount()).multiply(factor),
                    breakdown == null ? BigDecimal.ZERO : amount(breakdown.paxTotalTaxAmount()).multiply(factor),
                    taxBreakup(breakdown, ctx.rate())));
        }

        NdcSearchApi.PaxBreakdown adult = breakdown(offer, PaxType.ADT);
        Penalty changeFee = penalty(adult, "ChangeFee", supplierCurrency);
        Penalty cancelFee = penalty(adult, "CancelFee", supplierCurrency);

        SupplierOfferState state = new SupplierOfferState(ctx.connectorName(), ctx.serviceSupplier(), ctx.market(),
                response.responseId(), offer.offerId(), journeyIds);
        SupplierAccount account = ctx.account();
        return Optional.of(new FlightOffer(account.supplierName(), account.supplierType(), account.credentialId(),
                account.credential("display_name").orElse(null), journeys, paxFares, offerPrice, changeFee,
                cancelFee, isMultiCarrier(journeys), ctx.lcc(), state, null));
    }

    /** One way keeps the first journey, round trip the first and last (legacy option lists), multi-city all. */
    private static List<String> selectJourneys(List<String> journeyIds, TripType tripType) {
        return switch (tripType) {
            case ONE_WAY -> List.of(journeyIds.getFirst());
            case ROUND_TRIP -> journeyIds.size() < 2 ? List.of(journeyIds.getFirst())
                    : List.of(journeyIds.getFirst(), journeyIds.getLast());
            case MULTI_CITY -> List.copyOf(journeyIds);
        };
    }

    private static Journey mapJourney(NdcSearchApi.SearchResponse response, NdcSearchApi.Journey journey,
                                      Map<PaxType, Map<String, NdcSearchApi.SegmentDetail>> details,
                                      Map<String, NdcSearchApi.SegmentDetail> adultDetails, List<String> rules) {
        List<Segment> segments = new ArrayList<>();
        String priceClassName = null;
        String fareTypeName = "None";
        boolean anyPriceClass = false;
        String cabinCode = null;
        Map<PaxType, Baggage> baggage = new LinkedHashMap<>();
        for (String segmentRef : journey.segmentRefIds()) {
            NdcSearchApi.Segment segment = response.flightSegments() == null ? null
                    : response.flightSegments().get(segmentRef);
            if (segment == null) {
                return null;
            }
            NdcSearchApi.SegmentDetail adultDetail = adultDetails.get(segmentRef);
            String serviceClass = null;
            if (adultDetail != null) {
                NdcSearchApi.PriceClass priceClass = priceClass(response, adultDetail);
                if (priceClass != null) {
                    anyPriceClass = true;
                    priceClassName = priceClass.priceClassName();
                    fareTypeName = higherFare(fareTypeName, priceClass.fareDescription());
                    serviceClass = priceClass.priceClassName();
                } else {
                    serviceClass = adultDetail.cabinCode();
                }
                cabinCode = adultDetail.cabinCode();
            }
            for (Map.Entry<PaxType, Map<String, NdcSearchApi.SegmentDetail>> entry : details.entrySet()) {
                NdcSearchApi.SegmentDetail detail = entry.getValue().get(segmentRef);
                NdcSearchApi.Baggage bag = detail == null || detail.baggageDetailsRefId() == null
                        || response.baggageDetails() == null ? null
                        : response.baggageDetails().get(detail.baggageDetailsRefId());
                if (bag != null) {
                    baggage.put(entry.getKey(), new Baggage(entry.getKey(), bag.checkInBaggage(), bag.carryOnBaggage()));
                }
            }
            segments.add(new Segment(segment.origin(), segment.destination(),
                    parseDateTime(segment.departureDateTime()), parseDateTime(segment.arrivalDateTime()),
                    segment.departureTerminal(), segment.arrivalTerminal(), segment.flightTime(),
                    segment.marketingCarrierCode(), segment.marketingFlightNumber(),
                    segment.operatingCarrierCode(), segment.operatingFlightNumber(), segment.equipment(),
                    new SegmentFare(adultDetail == null || adultDetail.cabinCode() == null ? "" : adultDetail.cabinCode(),
                            adultDetail == null || adultDetail.rbd() == null ? "" : adultDetail.rbd(), serviceClass)));
        }
        if (segments.stream().anyMatch(s -> s.departure() == null || s.arrival() == null)) {
            return null;
        }
        String cabinClass = cabinCode == null ? "" : CABIN_NAMES.getOrDefault(cabinCode, cabinCode);
        JourneyFare fare = new JourneyFare(priceClassName,
                anyPriceClass ? FARE_DESCRIPTIONS.get(fareTypeName)[0] : null, rules,
                List.copyOf(baggage.values()));
        return new Journey(journey.origin(), journey.destination(),
                Math.max(journey.numberOfStops(), segments.size() - 1), cabinClass,
                segments.getLast().operatingCarrier(), segments, fare);
    }

    /** Legacy {@code defineRulesAndPenalties}: the adult rules of every segment, each under a header line. */
    private static List<String> rulesAndPenalties(NdcSearchApi.SearchResponse response,
                                                  Map<String, NdcSearchApi.SegmentDetail> adultDetails) {
        List<String> rules = new ArrayList<>();
        for (Map.Entry<String, NdcSearchApi.SegmentDetail> entry : adultDetails.entrySet()) {
            NdcSearchApi.PriceClass priceClass = priceClass(response, entry.getValue());
            if (priceClass == null) {
                continue;
            }
            NdcSearchApi.Segment segment = response.flightSegments() == null ? null
                    : response.flightSegments().get(entry.getKey());
            if (!rules.isEmpty()) {
                rules.add("--------------------------------------------------------------------------");
            }
            rules.add(" ############### rules and penalties for segment " + (segment == null ? null : segment.origin())
                    + " -> " + (segment == null ? null : segment.destination()) + " ###############");
            if (priceClass.rulesAndPenalties() != null) {
                rules.addAll(priceClass.rulesAndPenalties());
            }
        }
        return rules.isEmpty() ? null : rules;
    }

    private static Map<PaxType, Map<String, NdcSearchApi.SegmentDetail>> segmentDetailsByPax(NdcSearchApi.Offer offer) {
        Map<PaxType, Map<String, NdcSearchApi.SegmentDetail>> result = new LinkedHashMap<>();
        if (offer.passengerFareBreakdown() == null) {
            return result;
        }
        for (NdcSearchApi.PaxBreakdown breakdown : offer.passengerFareBreakdown()) {
            PaxType type = paxType(breakdown.passengerTypeCode());
            if (type == null || breakdown.segmentDetails() == null) {
                continue;
            }
            Map<String, NdcSearchApi.SegmentDetail> bySegment = result.computeIfAbsent(type, t -> new LinkedHashMap<>());
            for (NdcSearchApi.SegmentDetail detail : breakdown.segmentDetails()) {
                if (detail.segmentRefId() != null) {
                    bySegment.put(detail.segmentRefId(), detail);
                }
            }
        }
        return result;
    }

    private static NdcSearchApi.PaxBreakdown breakdown(NdcSearchApi.Offer offer, PaxType type) {
        if (offer.passengerFareBreakdown() == null) {
            return null;
        }
        return offer.passengerFareBreakdown().stream()
                .filter(b -> paxType(b.passengerTypeCode()) == type).findFirst().orElse(null);
    }

    private static NdcSearchApi.PriceClass priceClass(NdcSearchApi.SearchResponse response,
                                                      NdcSearchApi.SegmentDetail detail) {
        return detail.priceClassRefId() == null || response.priceClasses() == null ? null
                : response.priceClasses().get(detail.priceClassRefId());
    }

    /**
     * Change/cancel fee from the adult taxes ({@code ChangeFee}, {@code CancelFee}, with {@code %} for a
     * percentage). Legacy turned these into text and parsed the text back: a zero fee became 0 %, a fixed fee kept
     * the supplier currency. Legacy lost percentages other than 0 and 100 in that round trip; they are kept here.
     */
    private static Penalty penalty(NdcSearchApi.PaxBreakdown adult, String code, String supplierCurrency) {
        if (adult == null || adult.taxesAndFees() == null) {
            return null;
        }
        Penalty penalty = null;
        for (NdcSearchApi.Tax tax : adult.taxesAndFees()) {
            if (tax.code() == null || !tax.code().contains(code) || tax.amount() == null) {
                continue;
            }
            BigDecimal value = amount(tax.amount());
            boolean percent = tax.code().contains("%") || value.signum() == 0;
            penalty = new Penalty(value, percent, percent ? "" : supplierCurrency);
        }
        return penalty;
    }

    private static boolean isMultiCarrier(List<Journey> journeys) {
        Set<String> marketing = new HashSet<>();
        for (Journey journey : journeys) {
            for (Segment segment : journey.segments()) {
                marketing.add(segment.marketingCarrier());
                if (segment.marketingCarrier() != null
                        && !segment.marketingCarrier().equalsIgnoreCase(segment.operatingCarrier())) {
                    return true;
                }
            }
        }
        return marketing.size() > 1;
    }

    private static String higherFare(String current, String candidate) {
        if (candidate == null || !FARE_DESCRIPTIONS.containsKey(candidate)) {
            candidate = "PublicFare";
        }
        int currentPriority = Integer.parseInt(FARE_DESCRIPTIONS.get(current)[1]);
        int candidatePriority = Integer.parseInt(FARE_DESCRIPTIONS.get(candidate)[1]);
        return candidatePriority > currentPriority ? candidate : current;
    }

    static PaxType paxType(String code) {
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "ADT" -> PaxType.ADT;
            case "CHD" -> PaxType.CHD;
            case "INF" -> PaxType.INF;
            default -> null;
        };
    }

    /** Date and time as the supplier wrote them (legacy ignored the offset); {@code null} when unreadable. */
    static LocalDateTime parseDateTime(String value) {
        if (value == null || value.length() < 16) {
            return null;
        }
        try {
            String local = value.length() >= 19 ? value.substring(0, 19) : value.substring(0, 16) + ":00";
            return LocalDateTime.parse(local);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Legacy {@code OffersMapper.taxTypeToFlightTaxBreakup}: every {@code taxesAndFees} line of the passenger type, the
     * amount converted with the rate but not multiplied by the passenger count, as legacy did.
     */
    static List<FlightOffer.TaxItem> taxBreakup(NdcSearchApi.PaxBreakdown breakdown, BigDecimal rate) {
        if (breakdown == null || breakdown.taxesAndFees() == null) {
            return List.of();
        }
        List<FlightOffer.TaxItem> items = new ArrayList<>();
        for (NdcSearchApi.Tax tax : breakdown.taxesAndFees()) {
            if (tax != null) {
                items.add(new FlightOffer.TaxItem(tax.code(), convert(tax.amount(), rate)));
            }
        }
        return items;
    }

    private static BigDecimal amount(NdcSearchApi.Money money) {
        return money == null || money.amount() == null ? BigDecimal.ZERO : money.amount();
    }

    private static BigDecimal convert(NdcSearchApi.Money money, BigDecimal rate) {
        return amount(money).multiply(rate);
    }

    /** Legacy {@code CabinCodesMapper}: an unknown code is shown as is. */
    private static Map<String, String> cabinNames() {
        Map<String, String> names = new java.util.HashMap<>();
        for (String code : List.of("F", "A")) {
            names.put(code, "First");
        }
        for (String code : List.of("J", "C", "D", "Z", "R", "I", "X")) {
            names.put(code, "Business");
        }
        for (String code : List.of("W", "P")) {
            names.put(code, "Premium Economy");
        }
        for (String code : List.of("Y", "S", "H", "K", "L", "M", "N", "O", "Q", "T", "V", "G")) {
            names.put(code, "Economy");
        }
        for (String code : List.of("E", "U", "B")) {
            names.put(code, "Shuttle Service");
        }
        return Map.copyOf(names);
    }
}
