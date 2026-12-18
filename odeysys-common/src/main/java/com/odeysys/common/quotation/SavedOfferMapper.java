package com.odeysys.common.quotation;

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
import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The flight options of a saved quote, read as data from the legacy {@code FlightOption} /
 * {@code RoundTripFlightOption} blobs, in the legacy search response shape: port of
 * {@code FlightOptionToResponseDtoMapper.mapToResponseDto(bean, request, 0, 0)} as {@code SearchMyQuotesResult} called
 * it. Offers carry no {@code metadata} (legacy sent the whole supplier state, session tokens included, to the browser).
 */
@Component
@RequiredArgsConstructor
public class SavedOfferMapper {

    private static final Pattern PRICE_PATTERN = Pattern.compile("(\\d+(?:[.,]\\d+)?)");
    private static final Pattern DURATION_PART = Pattern.compile("(\\d+)([hm])");

    private final JsonMapper jsonMapper;

    /** Passenger counts of the quote's search ({@code FlightWidget}). */
    public record PaxCounts(int adults, int children, int infants) {
        int total() {
            return adults + children + infants;
        }
    }

    private record Maps(Map<String, SegmentType> segments, Map<String, JourneyType> journeys,
                        Map<String, PriceClassType> priceClasses, Map<String, BaggageDetailsType> baggage) {
    }

    /** One-way or multi-city options ({@code FlightOption}). */
    public OffersResponse oneWay(List<Obj> options, String tripType, PaxCounts pax) {
        boolean multiCity = "MultiCity".equalsIgnoreCase(tripType);
        Maps maps = maps();
        Map<String, OfferType> offers = new LinkedHashMap<>();
        for (Obj option : options) {
            Obj fare = obj(option, "flightFare");
            if (fare == null || total(fare, num(fare, "odeysysPrice"), num(fare, "discountPrice")) <= 0
                    || !connectionsValid(option, multiCity)) {
                continue;
            }
            List<String> journeyIds = new ArrayList<>();
            if (multiCity) {
                for (Obj segmentBean : objs(option, "OptionSegmentBean")) {
                    journeyIds.add(journey(segmentBean, objs(segmentBean, "flightlegs"), option,
                            str(segmentBean, "cabinClass"), maps));
                }
            } else {
                journeyIds.add(journey(option, objs(option, "flightlegs"), option, str(fare, "cabinClass"), maps));
            }
            List<PassengerFareBreakdown> breakdowns = new ArrayList<>();
            for (PaxCharge charge : charges(fare, fare, option, pax)) {
                List<SegmentDetailsType> details = new ArrayList<>();
                if (multiCity) {
                    for (Obj segmentBean : objs(option, "OptionSegmentBean")) {
                        details.addAll(segmentDetails(option, fare, objs(segmentBean, "flightlegs"), segmentBean,
                                charge.type, maps));
                    }
                } else {
                    details.addAll(segmentDetails(option, fare, objs(option, "flightlegs"), option, charge.type,
                            maps));
                }
                breakdowns.add(charge.breakdown(details));
            }
            offers.put(UUID.randomUUID().toString(), new OfferType(journeyIds, breakdowns,
                    priceDetails(fare, num(fare, "totalTax"), num(fare, "totalFees"), num(fare, "totalBaseFare"),
                            num(fare, "markupPrice"), num(fare, "discountPrice"), num(fare, "serviceChargePrice"),
                            num(fare, "odeysysPrice"), option, option),
                    properties(option, fare, bool(option, "isMultiCarrierForApplyRule"), bool(option, "sponsored"))));
        }
        return response(maps, offers, multiCity ? "MultiCity" : "OneWay");
    }

    /** Round-trip options ({@code RoundTripFlightOption}). */
    public OffersResponse roundTrip(List<Obj> options, PaxCounts pax) {
        Maps maps = maps();
        Map<String, OfferType> offers = new LinkedHashMap<>();
        for (Obj option : options) {
            Obj onward = obj(option, "onwardFlightOption");
            Obj back = obj(option, "returnFlightOption");
            Obj onwardFare = onward == null ? null : obj(onward, "flightFare");
            if (onwardFare == null || back == null || obj(back, "flightFare") == null
                    || total(onwardFare, num(option, "odeysysPrice"), num(option, "discountPrice")) <= 0
                    || !connectionsValid(onward, false) || !connectionsValid(back, false)) {
                continue;
            }
            List<String> journeyIds = new ArrayList<>();
            journeyIds.add(journey(onward, objs(onward, "flightlegs"), onward, str(onwardFare, "cabinClass"), maps));
            Obj backFare = obj(back, "flightFare");
            journeyIds.add(journey(back, objs(back, "flightlegs"), back, str(backFare, "cabinClass"), maps));
            List<PassengerFareBreakdown> breakdowns = new ArrayList<>();
            for (PaxCharge charge : charges(option, onwardFare, onward, pax)) {
                List<SegmentDetailsType> details = new ArrayList<>(
                        segmentDetails(onward, onwardFare, objs(onward, "flightlegs"), onward, charge.type, maps));
                details.addAll(segmentDetails(back, backFare, objs(back, "flightlegs"), back, charge.type, maps));
                breakdowns.add(charge.breakdown(details));
            }
            offers.put(UUID.randomUUID().toString(), new OfferType(journeyIds, breakdowns,
                    priceDetails(onwardFare, num(option, "totalTax"), num(option, "totalFee"),
                            num(option, "totalBaseFare"), num(option, "markupPrice"), num(option, "discountPrice"),
                            num(option, "serviceChargePrice"), num(option, "odeysysPrice"), option, onward),
                    properties(onward, onwardFare, bool(option, "isMultiCarrierForApplyRule"),
                            bool(option, "sponsored"))));
        }
        return response(maps, offers, "RoundTrip");
    }

    private Maps maps() {
        return new Maps(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>());
    }

    private static OffersResponse response(Maps maps, Map<String, OfferType> offers, String tripType) {
        return new OffersResponse(maps.segments(), maps.journeys(), maps.priceClasses(), maps.baggage(), offers,
                tripType);
    }

    // ---------------------------------------------------------------- journeys and segments

    private String journey(Obj source, List<Obj> legs, Obj option, String cabinClass, Maps maps) {
        List<String> segmentIds = new ArrayList<>();
        for (Obj leg : legs) {
            segmentIds.add(segment(leg, option, maps));
        }
        JourneyType journey = new JourneyType(str(source, "origin"), str(source, "destination"),
                Math.max(integer(source, "noOfTotalStops"), legs.size() - 1), segmentIds, cabinClass);
        String id = hash(journey);
        maps.journeys().putIfAbsent(id, journey);
        return id;
    }

    private String segment(Obj leg, Obj option, Maps maps) {
        SegmentType segment = new SegmentType(
                new AirportType(str(leg, "origin"), str(leg, "originName"), str(leg, "originCityName"), null),
                new AirportType(str(leg, "destination"), str(leg, "destinationName"),
                        str(leg, "destinationCityName"), null),
                str(leg, "depDate") + "T" + str(leg, "depTime"), str(leg, "arrDate") + "T" + str(leg, "arrTime"),
                str(leg, "depTerminal"), str(leg, "arrTerminal"), flightMinutes(leg),
                new CarrierType(str(leg, "operatedByAirline"), str(leg, "operatedByAirlineName"), null),
                new CarrierType(str(leg, "carrier"), str(leg, "carrierName"), str(leg, "flightNumber")),
                new CarrierType(str(option, "platingCarrier"), str(option, "platingCarrierName"), null),
                str(leg, "equipment"), leg.get("numSeatsAvailable") instanceof Number n ? n.intValue() : null);
        String id = hash(segment);
        maps.segments().putIfAbsent(id, segment);
        return id;
    }

    /** Legacy {@code calculateFlightTime}; text that is not a number gives 0 (legacy failed the whole list). */
    static int flightMinutes(Obj leg) {
        int flightTime = integer(leg, "flightTime");
        if (flightTime > 0) {
            return flightTime;
        }
        String text = str(leg, "flightTimeStr");
        if (text == null) {
            text = hoursToMinutes(str(leg, "journeyDuration"));
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String hoursToMinutes(String duration) {
        if (duration == null) {
            return "0";
        }
        long minutes = 0;
        Matcher matcher = DURATION_PART.matcher(duration);
        while (matcher.find()) {
            long value = Long.parseLong(matcher.group(1));
            minutes += "h".equals(matcher.group(2)) ? value * 60 : value;
        }
        return String.valueOf(minutes);
    }

    private List<SegmentDetailsType> segmentDetails(Obj option, Obj fare, List<Obj> legs, Obj baggageSource,
                                                    String paxType, Maps maps) {
        List<SegmentDetailsType> details = new ArrayList<>();
        for (Obj leg : legs) {
            String segmentId = segment(leg, option, maps);
            PriceClassType priceClass = new PriceClassType(str(fare, "fareBrand"), str(fare, "fareType"),
                    str(leg, "classOfService"), strings(option.get("ndcRulesAndPenalties")));
            String priceClassId = hash(priceClass);
            maps.priceClasses().putIfAbsent(priceClassId, priceClass);
            String prefix = switch (paxType) {
                case "CHD" -> "child";
                case "INF" -> "infant";
                default -> "adult";
            };
            String carryOn = str(baggageSource, prefix + "HandBaggage");
            BaggageDetailsType baggage = new BaggageDetailsType(carryOn == null || carryOn.isEmpty() ? null : carryOn,
                    str(baggageSource, prefix + "CheckinBaggage"));
            String baggageId = hash(baggage);
            maps.baggage().putIfAbsent(baggageId, baggage);
            details.add(new SegmentDetailsType(segmentId, priceClassId, baggageId, str(leg, "cabinClass"),
                    str(leg, "bookingClass")));
        }
        return details;
    }

    /** Legacy {@code FlightLegConnectionValidator}: no leg departs before the previous one arrives. */
    static boolean connectionsValid(Obj option, boolean multiCity) {
        try {
            if (multiCity) {
                for (Obj segmentBean : objs(option, "OptionSegmentBean")) {
                    if (!legsInOrder(objs(segmentBean, "flightlegs"))) {
                        return false;
                    }
                }
                return true;
            }
            return legsInOrder(objs(option, "flightlegs"));
        } catch (RuntimeException e) {
            // Legacy failed the whole list on an unreadable date; the option is left out instead.
            return false;
        }
    }

    private static boolean legsInOrder(List<Obj> legs) {
        for (int i = 1; i < legs.size(); i++) {
            LocalDateTime arrival = LocalDateTime.of(LocalDate.parse(str(legs.get(i - 1), "arrDate")),
                    LocalTime.parse(str(legs.get(i - 1), "arrTime")));
            LocalDateTime departure = LocalDateTime.of(LocalDate.parse(str(legs.get(i), "depDate")),
                    LocalTime.parse(str(legs.get(i), "depTime")));
            if (departure.isBefore(arrival)) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- prices

    /** Legacy {@code FlightPricesUtil.getUpdatedPrice}: selling price + agency and agent markup - discount. */
    private static double total(Obj fare, double sellingPrice, double discount) {
        return sellingPrice + num(fare, "agencyMarkup") + num(fare, "agentMarkup") - discount;
    }

    private PriceDetailsType priceDetails(Obj fare, double taxes, double fees, double base, double markup,
                                          double discount, double serviceCharge, double sellingPrice, Obj offerSource,
                                          Obj servicesSource) {
        String currency = str(fare, "currency");
        double agencyMarkup = num(fare, "agencyMarkup");
        double agentMarkup = num(fare, "agentMarkup");
        double taxesAndFees = taxes + fees;
        double totalBase = base + markup + agencyMarkup + agentMarkup;
        double withoutRules = taxesAndFees + totalBase;
        double total = total(fare, sellingPrice, discount);
        double bundled = num(fare, "bundledServiceCharge");
        Integer offerId = offerSource.get("offerId") instanceof Number n ? n.intValue() : null;
        List<Object> services = new ArrayList<>();
        for (Obj service : objs(servicesSource, "includedServies")) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("name", str(service, "includedServies"));
            item.put("description", str(service, "includeServiceDesc"));
            services.add(item);
        }
        return new PriceDetailsType(money(taxesAndFees, currency), money(totalBase, currency),
                money(discount, currency), money(serviceCharge, currency), money(withoutRules, currency),
                money(withoutRules - discount, currency), money(withoutRules + serviceCharge, currency),
                bundled > 0 ? money(bundled, currency) : null,
                ceil(total, currency), ceil(total, currency), money(agentMarkup, currency),
                offerId == null ? null : new DiscountOffer(offerId, str(offerSource, "offerImgPath"),
                        str(offerSource, "offerDesc")),
                services.isEmpty() ? null : services);
    }

    /** Legacy {@code createMoneyDto(amount, currency, 1, 2)}: HALF_UP to 2 decimals. */
    private static Money money(double amount, String currency) {
        return new Money(BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP), currency);
    }

    /** Legacy {@code createMoneyDto(amount, currency, 0, 0)}: up to a whole unit. */
    private static Money ceil(double amount, String currency) {
        return new Money(BigDecimal.valueOf(amount).setScale(0, RoundingMode.CEILING), currency);
    }

    private record PaxCharge(String type, int count, double taxes, double fees, double base, double markup,
                             double discount, double serviceCharge, double agencyShare, double agentShare,
                             String currency, TaxType changeFees, TaxType cancelFees) {

        PassengerFareBreakdown breakdown(List<SegmentDetailsType> details) {
            double totalBase = base + markup + agencyShare + agentShare;
            return new PassengerFareBreakdown(type, count, money(taxes + fees, currency), money(totalBase, currency),
                    money(totalBase - discount, currency), money(discount, currency), money(serviceCharge, currency),
                    changeFees, cancelFees, details);
        }
    }

    /**
     * Legacy {@code PaxPriceCalculation}: per type amounts from {@code amounts} (the fare, or the round-trip option
     * with {@code Fee} instead of {@code Fees}), markups shared by passenger count, penalties from {@code fare}.
     */
    private List<PaxCharge> charges(Obj amounts, Obj fare, Obj option, PaxCounts pax) {
        List<PaxCharge> charges = new ArrayList<>();
        int total = pax.total();
        String feeSuffix = amounts == fare ? "Fees" : "Fee";
        String[][] types = {{"ADT", "adult"}, {"CHD", "child"}, {"INF", "infant"}};
        int[] counts = {pax.adults(), pax.children(), pax.infants()};
        String supplierCurrency = str(option, "supplierCurrency");
        for (int i = 0; i < types.length; i++) {
            int count = counts[i];
            if (count <= 0 || total <= 0) {
                continue;
            }
            String p = types[i][1];
            charges.add(new PaxCharge(types[i][0], count, num(amounts, p + "Tax"), num(amounts, p + feeSuffix),
                    num(amounts, p + "BaseFare"), num(amounts, p + "MarkupPrice"), num(amounts, p + "DiscountPrice"),
                    num(amounts, p + "ServiceChargePrice"), num(fare, "agencyMarkup") / total * count,
                    num(fare, "agentMarkup") / total * count, str(fare, "currency"),
                    penalty(str(fare, "changePanelty"), "ChangeFee", supplierCurrency),
                    penalty(str(fare, "cancelPanelty"), "CancelFee", supplierCurrency)));
        }
        return charges;
    }

    /** Legacy {@code createPenaltyTaxType}, including its code-less fee when the text has no number. */
    static TaxType penalty(String text, String feeType, String currency) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("non refundable") || lower.contains("not permitted")) {
            return new TaxType(feeType + "%", new Money(BigDecimal.valueOf(100.0), ""));
        }
        if (lower.contains("cancellation permitted") || lower.contains("change permitted")) {
            return new TaxType(feeType + "%", new Money(BigDecimal.valueOf(0.0), ""));
        }
        if (lower.contains("percentage")) {
            try {
                return new TaxType(feeType + "%",
                        new Money(BigDecimal.valueOf(Double.parseDouble(text.split(" ")[0])), ""));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        Matcher matcher = PRICE_PATTERN.matcher(text);
        if (matcher.find()) {
            try {
                return new TaxType(feeType, new Money(
                        BigDecimal.valueOf(Double.parseDouble(matcher.group(1).replace(",", "."))), currency));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new TaxType(null, new Money(null, ""));
    }

    private static OfferProperties properties(Obj option, Obj fare, boolean multiCarrier, boolean sponsored) {
        Obj props = obj(option, "offerProperties");
        return new OfferProperties(str(option, "serviceVendor"), str(fare, "refundableInfo"), multiCarrier,
                bool(option, "isHazUmarhJed"), null,
                props == null ? null : bool(props, "isRefundable"),
                props == null ? null : bool(props, "withBaggage"),
                props == null ? null : props.get("supplierType") instanceof Number n ? n.intValue() : null,
                props != null && sponsored);
    }

    // ---------------------------------------------------------------- field access

    static String str(Obj obj, String name) {
        Object value = obj == null ? null : obj.get(name);
        return value == null ? null : value.toString();
    }

    static double num(Obj obj, String name) {
        Object value = obj == null ? null : obj.get(name);
        return value instanceof Number n ? n.doubleValue() : 0;
    }

    static int integer(Obj obj, String name) {
        Object value = obj == null ? null : obj.get(name);
        return value instanceof Number n ? n.intValue() : 0;
    }

    static boolean bool(Obj obj, String name) {
        return obj != null && Boolean.TRUE.equals(obj.get(name));
    }

    static Obj obj(Obj obj, String name) {
        Object value = obj == null ? null : obj.get(name);
        return value instanceof Obj o ? o : null;
    }

    static List<Obj> objs(Obj obj, String name) {
        Object value = obj == null ? null : obj.get(name);
        List<Obj> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Obj o) {
                    out.add(o);
                }
            }
        }
        return out;
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            out.add(item == null ? null : item.toString());
        }
        return out;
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
}
