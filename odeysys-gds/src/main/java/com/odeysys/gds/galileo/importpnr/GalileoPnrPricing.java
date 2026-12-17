package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.galileo.GalileoSoap;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.Segment;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.StoredFare;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.Traveler;
import com.odeysys.gds.galileo.importpnr.PricedFare.BookingInfo;
import com.odeysys.gds.galileo.importpnr.PricedFare.FareInfo;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.odeysys.gds.galileo.GalileoSoap.children;
import static com.odeysys.gds.galileo.GalileoSoap.escape;

/**
 * Prices the flights of a PNR: port of legacy {@code GalileoUtil.getAirPricingReqImportPNR},
 * {@code GalileoWSUtil.parsePricingResponseForImportPNR} and {@code GalileoResponseUtil.getFareDetails_AirPrice}.
 */
final class GalileoPnrPricing {

    static final String MSG_NO_LONGER = "This fare is no longer available at the held price. Please search again to get "
            + "the latest available fare.";
    static final String MSG_UNREADABLE = "Response not Available";

    private static final List<String> FARE_ATTRIBUTES = List.of("Key", "TotalPrice", "BasePrice",
            "ApproximateTotalPrice", "ApproximateBasePrice", "ApproximateTaxes", "Taxes", "LatestTicketingTime",
            "PricingMethod", "Refundable", "IncludesVAT", "ETicketability", "PlatingCarrier", "ProviderCode");
    private static final List<String> FARE_INFO_ATTRIBUTES = List.of("Key", "FareBasis", "PassengerTypeCode", "Origin",
            "Destination", "EffectiveDate", "DepartureDate", "Amount", "NotValidBefore", "NotValidAfter", "TaxAmount");
    /** The PNR stores a fare basis per passenger type, the pricing answers the plain one. */
    private static final List<String> FARE_BASIS_SUFFIXES = List.of("CNN", "INF", "CH", "IN");
    private static final String PRIVATE = "GuaranteedUsingAirlinePrivateFare";

    private GalileoPnrPricing() {
    }

    // ---------------------------------------------------------------- request

    static String request(SupplierAccount account, GalileoPnr pnr) {
        StringBuilder xml = new StringBuilder("<air:AirPriceReq ").append(GalileoUapi.caller(account)).append('>')
                .append("<com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/><air:AirItinerary>");
        for (List<Segment> journey : pnr.journeys()) {
            for (int i = 0; i < journey.size(); i++) {
                segment(xml, journey.get(i), i < journey.size() - 1);
            }
        }
        xml.append("</air:AirItinerary><air:AirPricingModifiers FaresIndicator=\"AllFares\"><air:BrandModifiers>")
                .append("<air:FareFamilyDisplay ModifierType=\"MaintainBookingCode\"/></air:BrandModifiers>")
                .append("</air:AirPricingModifiers>");
        List<Traveler> travelers = new ArrayList<>();
        for (String type : List.of("ADT", "CNN", "INF")) {
            pnr.travelers().stream().filter(t -> t.type().equals(type)).forEach(travelers::add);
        }
        for (int i = 0; i < travelers.size(); i++) {
            Traveler traveler = travelers.get(i);
            xml.append("<com:SearchPassenger Code=\"").append(traveler.type()).append("\" BookingTravelerRef=\"T")
                    .append(i + 1).append('"');
            switch (traveler.type()) {
                case "CNN" -> xml.append(" Age=\"").append(traveler.age()).append('"');
                case "INF" -> xml.append(" Age=\"1\"");
                default -> { }
            }
            xml.append("/>");
        }
        xml.append("<air:AirPricingCommand>");
        for (Segment segment : pnr.segments()) {
            xml.append("<air:AirSegmentPricingModifiers CabinClass=\"").append(escape(segment.cabinClass()))
                    .append("\" AirSegmentRef=\"").append(escape(segment.key()))
                    .append("\"><air:PermittedBookingCodes><air:BookingCode Code=\"")
                    .append(escape(segment.bookingClass()))
                    .append("\"/></air:PermittedBookingCodes></air:AirSegmentPricingModifiers>");
        }
        return xml.append("</air:AirPricingCommand></air:AirPriceReq>").toString();
    }

    private static void segment(StringBuilder xml, Segment segment, boolean connection) {
        xml.append("<air:AirSegment");
        attribute(xml, "Key", segment.key());
        attribute(xml, "Group", segment.group());
        attribute(xml, "CabinClass", segment.cabinClass());
        attribute(xml, "Carrier", segment.carrier());
        attribute(xml, "FlightNumber", segment.flightNumber());
        attribute(xml, "Origin", segment.origin());
        attribute(xml, "Destination", segment.destination());
        attribute(xml, "DepartureTime", segment.departure());
        attribute(xml, "ArrivalTime", segment.arrival());
        attribute(xml, "ClassOfService", segment.bookingClass());
        attribute(xml, "FlightTime", segment.flightMinutes() == 0 ? "" : String.valueOf(segment.flightMinutes()));
        attribute(xml, "Equipment", segment.equipment());
        if (!segment.extra().containsKey("ProviderCode")) {
            attribute(xml, "ProviderCode", "1G");
        }
        segment.extra().forEach((name, value) -> attribute(xml, name, value));
        xml.append('>').append(connection ? "<air:Connection/>" : "").append("</air:AirSegment>");
    }

    static void attribute(StringBuilder xml, String name, String value) {
        if (value != null && !value.isBlank()) {
            xml.append(' ').append(name).append("=\"").append(escape(value)).append('"');
        }
    }

    // ---------------------------------------------------------------- answer

    static Pricing read(Document document, SupplierAccount account, GalileoPnr pnr, PriceRequest request,
                        JsonMapper json) {
        Money money = new Money(account.currency(), request.rate());
        List<Element> solutions = GalileoSoap.all(document, "AirPriceResult").stream()
                .flatMap(result -> children(result, "AirPricingSolution").stream()).toList();
        if (solutions.isEmpty()) {
            return new Pricing.Failed(MSG_UNREADABLE);
        }
        Optional<Element> held = heldSolution(solutions, pnr, request, money);
        // Galileo answers the whole fare family, the cheapest brand first: guessing would change fare and baggage.
        if (held.isEmpty() && solutions.size() > 1) {
            return new Pricing.Failed(MSG_NO_LONGER);
        }
        Element solution = held.orElse(solutions.getFirst());
        List<Element> elements = children(solution, "AirPricingInfo");
        List<PricedFare> fares = elements.stream().map(e -> fare(e, pnr, elements)).toList();
        if (fares.isEmpty() || fares.stream().anyMatch(f -> f.bookings().size() != pnr.segments().size())
                || !pricesEveryone(fares, pnr)) {
            return new Pricing.Failed(MSG_UNREADABLE);
        }
        BigDecimal supplierTotal = money.parse(solution.getAttribute("TotalPrice"));
        BigDecimal supplierTaxes = money.parse(solution.getAttribute("Taxes"));
        FlightOffer.Price price = new FlightOffer.Price(money.convert(supplierTotal.subtract(supplierTaxes)),
                money.convert(supplierTaxes), money.convert(supplierTotal), request.currency(), supplierTotal,
                account.currency(), request.rate());

        Element adult = elements.get(indexOf(fares, "ADT"));
        String plating = adult.getAttribute("PlatingCarrier");
        FlightOffer offer = new FlightOffer(account.supplierName(), null, account.credentialId(),
                account.credential("display_name").or(() -> account.credential("displayname")).orElse("Gal"),
                journeys(pnr, elements, fares, plating), paxFares(elements, fares, pnr, money), price,
                penalty(adult, "ChangePenalty", money), penalty(adult, "CancelPenalty", money),
                pnr.segments().stream().anyMatch(s -> !s.carrier().equalsIgnoreCase(plating)
                        || !s.carrier().equalsIgnoreCase(s.operatingCarrier())), false, null, null);
        List<String> fareBases = fares.stream().flatMap(f -> f.fareInfos().stream())
                .map(f -> f.attributes().get("FareBasis")).filter(Objects::nonNull).toList();
        boolean negotiated = elements.stream().flatMap(e -> children(e, "FareInfo").stream())
                .anyMatch(f -> "true".equalsIgnoreCase(f.getAttribute("NegotiatedFare")));
        return new Pricing.Priced(offer, fareBases,
                fares.stream().map(PricedFare::accountCode).filter(Objects::nonNull).findFirst().orElse(null),
                negotiated, json.writeValueAsString(
                new PricedFare.Solution(solution.getAttribute("TotalPrice"), fares)));
    }

    /** The solution with the fare bases of the PNR, else the one at the price shown or stored before. */
    private static Optional<Element> heldSolution(List<Element> solutions, GalileoPnr pnr, PriceRequest request,
                                                  Money money) {
        Set<String> booked = normalized(pnr.fares().stream().flatMap(f -> f.fareBases().stream()).toList());
        if (!booked.isEmpty()) {
            Optional<Element> sameFare = solutions.stream().filter(s -> normalized(children(s, "AirPricingInfo")
                    .stream().flatMap(f -> children(f, "FareInfo").stream()).map(f -> f.getAttribute("FareBasis"))
                    .toList()).equals(booked)).findFirst();
            if (sameFare.isPresent()) {
                return sameFare;
            }
        }
        BigDecimal wanted = request.heldTotal() != null ? request.heldTotal() : storedTotal(pnr, money);
        return wanted == null ? Optional.empty() : solutions.stream().filter(s -> money.convert(
                money.parse(s.getAttribute("TotalPrice"))).compareTo(wanted) == 0).findFirst();
    }

    private static BigDecimal storedTotal(GalileoPnr pnr, Money money) {
        BigDecimal total = BigDecimal.ZERO;
        for (StoredFare fare : pnr.fares()) {
            if (!fare.totalPrice().startsWith(money.currency())) {
                return null;
            }
            total = total.add(money.parse(fare.totalPrice()).multiply(BigDecimal.valueOf(fare.travelers())));
        }
        return total.signum() == 0 ? null : money.convert(total);
    }

    static Set<String> normalized(Collection<String> fareBases) {
        return fareBases.stream().map(b -> b.trim().toUpperCase(Locale.ROOT)).filter(b -> !b.isEmpty())
                .map(b -> FARE_BASIS_SUFFIXES.stream().filter(s -> b.length() > s.length() && b.endsWith(s))
                        .findFirst().map(s -> b.substring(0, b.length() - s.length())).orElse(b))
                .collect(Collectors.toSet());
    }

    private static PricedFare fare(Element fare, GalileoPnr pnr, List<Element> all) {
        List<Element> types = children(fare, "PassengerType");
        String type = type(fare);
        int ofType = (int) pnr.travelers().stream().filter(t -> t.type().equals(type)).count();
        boolean only = all.stream().filter(other -> type(other).equals(type)).count() == 1;
        Element fareInfo = children(fare, "FareInfo").stream().filter(f ->
                "AirlinePrivateFare".equalsIgnoreCase(f.getAttribute("PrivateFare"))
                        && !children(f, "AccountCode").isEmpty()).findFirst().orElse(null);
        return new PricedFare(type, type.equals("CNN") ? GalileoPnrReader.number(types.getFirst().getAttribute("Age")) : 0,
                only ? ofType : types.size(), attributes(fare, FARE_ATTRIBUTES),
                children(fare, "FareInfo").stream().map(GalileoPnrPricing::fareInfo).toList(),
                children(fare, "BookingInfo").stream().map(b -> new BookingInfo(b.getAttribute("BookingCode"),
                        b.getAttribute("CabinClass"), b.getAttribute("FareInfoRef"))).toList(),
                fareInfo == null || !PRIVATE.equalsIgnoreCase(fare.getAttribute("PricingMethod")) ? null
                        : children(fareInfo, "AccountCode").getFirst().getAttribute("Code"));
    }

    private static String type(Element fare) {
        return children(fare, "PassengerType").getFirst().getAttribute("Code").toUpperCase(Locale.ROOT);
    }

    private static FareInfo fareInfo(Element info) {
        Optional<Element> brand = children(info, "Brand").stream().findFirst();
        return new FareInfo(attributes(info, FARE_INFO_ATTRIBUTES),
                brand.map(b -> b.getAttribute("BrandID")).filter(b -> !b.isBlank()).orElse(null),
                brand.map(b -> b.getAttribute("BrandTier")).filter(b -> !b.isBlank()).orElse(null));
    }

    private static Map<String, String> attributes(Element element, List<String> names) {
        Map<String, String> values = new LinkedHashMap<>();
        names.stream().filter(name -> !element.getAttribute(name).isBlank())
                .forEach(name -> values.put(name, element.getAttribute(name)));
        return values;
    }

    /** Every traveler has exactly one fare, children by their age. */
    private static boolean pricesEveryone(List<PricedFare> fares, GalileoPnr pnr) {
        for (String type : List.of("ADT", "CNN", "INF")) {
            int priced = fares.stream().filter(f -> f.type().equals(type)).mapToInt(PricedFare::travelers).sum();
            if (priced != pnr.travelers().stream().filter(t -> t.type().equals(type)).count()) {
                return false;
            }
        }
        return indexOf(fares, "ADT") >= 0;
    }

    private static int indexOf(List<PricedFare> fares, String type) {
        for (int i = 0; i < fares.size(); i++) {
            if (fares.get(i).type().equals(type)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- offer

    private static List<FlightOffer.Journey> journeys(GalileoPnr pnr, List<Element> elements, List<PricedFare> fares,
                                                      String plating) {
        PricedFare adult = fares.get(indexOf(fares, "ADT"));
        String brand = children(elements.get(indexOf(fares, "ADT")), "FareInfo").stream()
                .flatMap(f -> children(f, "Brand").stream()).map(b -> b.getAttribute("Name"))
                .filter(b -> !b.isBlank()).reduce((a, b) -> b).orElse(null);
        String fareType = !PRIVATE.equalsIgnoreCase(adult.attributes().get("PricingMethod")) ? "Published Fare"
                : adult.accountCode() == null ? "Private Fare" : "Corporate Fare";
        List<FlightOffer.Journey> journeys = new ArrayList<>();
        int flight = 0;
        for (List<Segment> journey : pnr.journeys()) {
            List<FlightOffer.Segment> segments = new ArrayList<>();
            for (Segment s : journey) {
                BookingInfo booking = adult.bookings().get(flight++);
                segments.add(new FlightOffer.Segment(s.origin(), s.destination(), s.departs(), s.arrives(),
                        s.departureTerminal(), s.arrivalTerminal(), s.flightMinutes(), s.carrier(), s.flightNumber(),
                        s.operatingCarrier(), s.operatingFlightNumber(), s.equipment(),
                        new FlightOffer.SegmentFare(booking.cabinClass(), booking.bookingCode(), s.bookingClass())));
            }
            String origin = journey.getFirst().origin();
            String destination = journey.getLast().destination();
            List<FlightOffer.Baggage> baggage = new ArrayList<>();
            for (String type : List.of("ADT", "CNN", "INF")) {
                int index = indexOf(fares, type);
                if (index >= 0) {
                    baggage.add(new FlightOffer.Baggage(GalileoPnrReader.paxType(type),
                            checkIn(elements.get(index), origin, destination), null));
                }
            }
            journeys.add(new FlightOffer.Journey(origin, destination, journey.size() - 1,
                    journey.getFirst().cabinClass(), plating, segments,
                    new FlightOffer.JourneyFare(brand, fareType, null, baggage)));
        }
        return journeys;
    }

    /** The allowance of the journey, else the first one that starts or ends like it. */
    private static String checkIn(Element fare, String origin, String destination) {
        List<Element> infos = children(fare, "BaggageAllowances").stream()
                .flatMap(a -> children(a, "BaggageAllowanceInfo").stream()).toList();
        return infos.stream().filter(i -> origin.equals(i.getAttribute("Origin"))
                        && destination.equals(i.getAttribute("Destination"))).findFirst()
                .or(() -> infos.stream().filter(i -> origin.equals(i.getAttribute("Origin"))
                        || destination.equals(i.getAttribute("Destination"))).findFirst())
                .flatMap(i -> GalileoSoap.first(i, "Text")).map(Element::getTextContent).map(String::trim)
                .orElse(null);
    }

    private static List<FlightOffer.PaxFare> paxFares(List<Element> elements, List<PricedFare> fares, GalileoPnr pnr,
                                                      Money money) {
        List<FlightOffer.PaxFare> paxFares = new ArrayList<>();
        for (PaxType type : PaxType.values()) {
            BigDecimal total = BigDecimal.ZERO;
            BigDecimal taxes = BigDecimal.ZERO;
            int count = 0;
            List<FlightOffer.TaxItem> items = List.of();
            for (int i = 0; i < fares.size(); i++) {
                PricedFare fare = fares.get(i);
                if (GalileoPnrReader.paxType(fare.type()) != type) {
                    continue;
                }
                BigDecimal travelers = BigDecimal.valueOf(fare.travelers());
                total = total.add(money.parse(fare.attributes().get("TotalPrice")).multiply(travelers));
                taxes = taxes.add(money.parse(fare.attributes().get("Taxes")).multiply(travelers));
                if (count == 0) {
                    items = children(elements.get(i), "TaxInfo").stream().map(t -> new FlightOffer.TaxItem(
                            t.getAttribute("Category").trim(), money.convert(money.parse(t.getAttribute("Amount")))))
                            .toList();
                }
                count += fare.travelers();
            }
            if (count > 0) {
                paxFares.add(new FlightOffer.PaxFare(type, count, money.convert(total.subtract(taxes)),
                        money.convert(taxes), items));
            }
        }
        return paxFares;
    }

    /** Percentages keep no currency; an amount stays in the supplier's currency, as legacy. */
    private static FlightOffer.Penalty penalty(Element fare, String name, Money money) {
        FlightOffer.Penalty penalty = null;
        for (Element element : children(fare, name)) {
            for (Element percentage : children(element, "Percentage")) {
                penalty = new FlightOffer.Penalty(new BigDecimal(percentage.getTextContent().trim()), true, "");
            }
            for (Element amount : children(element, "Amount")) {
                BigDecimal value = money.parse(amount.getTextContent().trim());
                penalty = value.signum() == 0 ? new FlightOffer.Penalty(BigDecimal.ZERO, true, "")
                        : new FlightOffer.Penalty(value, false, money.currency());
            }
        }
        return penalty;
    }

    /** Galileo writes the currency in front of every amount; it must be the account's. */
    record Money(String currency, BigDecimal rate) {

        BigDecimal parse(String value) {
            if (value == null || value.isBlank()) {
                return BigDecimal.ZERO;
            }
            if (!value.startsWith(currency)) {
                throw new IllegalArgumentException("amount not in " + currency);
            }
            return new BigDecimal(value.substring(currency.length()));
        }

        /** Legacy {@code DecimalFormat("#.00")}. */
        BigDecimal convert(BigDecimal amount) {
            return amount.multiply(rate).setScale(2, RoundingMode.HALF_EVEN);
        }
    }
}
