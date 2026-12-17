package com.odeysys.gds.amadeus;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SupplierAmounts;
import com.odeysys.gds.amadeus.AmadeusPnr.Segment;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.escape;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.amadeus.AmadeusPnrReply.text;

/**
 * Prices the flights of a PNR without touching it: port of legacy
 * {@code AmadeusRequestUtil.getFareInformativePricingWithoutPNRForImporPNR} and
 * {@code AmadeusResponseUtil.parseFareInformativePricingForImportPNR}.
 */
final class AmadeusPnrPricing {

    static final String ACTION = "Fare_InformativePricingWithoutPNR_action";
    static final String MSG_CURRENCY = "Amadeus priced this PNR in another currency than the credential's.";
    static final String MSG_UNREADABLE = "Response not Available";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("ddMMyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmm");
    /** The passenger types in the order of the request, and how Amadeus names them in the answer. */
    private static final List<String> TYPES = List.of("ADT", "CHD", "INF");

    private AmadeusPnrPricing() {
    }

    // ---------------------------------------------------------------- request

    /** Adults, children and infants in groups; every flight in the class it is booked in; in the given currency. */
    static String request(AmadeusPnr pnr, String currency) {
        StringBuilder xml = new StringBuilder("<Fare_InformativePricingWithoutPNR xmlns=\"http://xml.amadeus.com/"
                + "TIPNRQ_15_1_1A\">");
        int group = 1;
        int traveler = 1;
        for (String type : types(pnr)) {
            int count = pnr.count(type);
            xml.append("<passengersGroup><segmentRepetitionControl><segmentControlDetails><quantity>").append(group++)
                    .append("</quantity><numberOfUnits>").append(count).append("</numberOfUnits>")
                    .append("</segmentControlDetails></segmentRepetitionControl><travellersID>");
            for (int i = 1; i <= count; i++) {
                // Infants are numbered after their adults, from 1.
                xml.append("<travellerDetails><measurementValue>").append(type.equals("INF") ? i : traveler++)
                        .append("</measurementValue></travellerDetails>");
            }
            xml.append("</travellersID>");
            if (type.equals("CHD")) {
                xml.append("<discountPtc><valueQualifier>CH</valueQualifier></discountPtc>");
            } else if (type.equals("INF")) {
                xml.append("<discountPtc><valueQualifier>INF</valueQualifier><fareDetails><qualifier>766</qualifier>"
                        + "</fareDetails></discountPtc>");
            }
            xml.append("</passengersGroup>");
        }
        int item = 1;
        for (Segment s : pnr.segments()) {
            xml.append("<segmentGroup><segmentInformation><flightDate><departureDate>")
                    .append(s.departure().format(DATE)).append("</departureDate><departureTime>")
                    .append(s.departure().format(TIME)).append("</departureTime><arrivalDate>")
                    .append(s.arrival().format(DATE)).append("</arrivalDate><arrivalTime>")
                    .append(s.arrival().format(TIME)).append("</arrivalTime></flightDate><boardPointDetails>")
                    .append("<trueLocationId>").append(escape(s.origin())).append("</trueLocationId>")
                    .append("</boardPointDetails><offpointDetails><trueLocationId>").append(escape(s.destination()))
                    .append("</trueLocationId></offpointDetails><companyDetails><marketingCompany>")
                    .append(escape(s.carrier())).append("</marketingCompany><operatingCompany>")
                    .append(escape(s.operatingCarrier())).append("</operatingCompany></companyDetails>")
                    .append("<flightIdentification><flightNumber>").append(escape(s.flightNumber()))
                    .append("</flightNumber><bookingClass>").append(escape(s.bookingClass()))
                    .append("</bookingClass></flightIdentification><flightTypeDetails><flightIndicator>1")
                    .append("</flightIndicator></flightTypeDetails><itemNumber>").append(item++)
                    .append("</itemNumber></segmentInformation></segmentGroup>");
        }
        // Published and unifares, in the credential's currency; deal codes are not sent.
        return xml.append("<pricingOptionGroup><pricingOptionKey><pricingOptionKey>RP</pricingOptionKey>"
                        + "</pricingOptionKey></pricingOptionGroup><pricingOptionGroup><pricingOptionKey>"
                        + "<pricingOptionKey>RU</pricingOptionKey></pricingOptionKey></pricingOptionGroup>"
                        + "<pricingOptionGroup><pricingOptionKey><pricingOptionKey>FCO</pricingOptionKey>"
                        + "</pricingOptionKey><currency><firstCurrencyDetails><currencyQualifier>FCO"
                        + "</currencyQualifier><currencyIsoCode>").append(escape(currency))
                .append("</currencyIsoCode></firstCurrencyDetails></currency></pricingOptionGroup>")
                .append("</Fare_InformativePricingWithoutPNR>").toString();
    }

    private static List<String> types(AmadeusPnr pnr) {
        return TYPES.stream().filter(t -> pnr.count(t) > 0).toList();
    }

    // ---------------------------------------------------------------- answer

    /** The refusal of the answer, empty when it priced. */
    static Optional<String> error(Document document) {
        List<Element> groups = all(document, "errorGroup");
        if (groups.isEmpty()) {
            return Optional.empty();
        }
        String text = groups.stream().flatMap(g -> all(g, "freeText").stream()).map(Element::getTextContent)
                .map(String::trim).filter(t -> !t.isEmpty()).collect(Collectors.joining(" "));
        return Optional.of(!text.isEmpty() ? text : groups.stream().flatMap(g -> all(g, "errorCode").stream())
                .map(Element::getTextContent).map(String::trim).findFirst().map(c -> "Amadeus error " + c)
                .orElse(MSG_UNREADABLE));
    }

    /** One passenger type of the answer; amounts per traveler. */
    private record TypeFare(Element group, String type, int quantity, BigDecimal base, BigDecimal total) {

        BigDecimal taxes() {
            return total.subtract(base);
        }
    }

    static Pricing read(Document document, SupplierAccount account, AmadeusPnr pnr, PriceRequest request,
                        JsonMapper json) {
        List<Element> groups = first(document, "Fare_InformativePricingWithoutPNRReply")
                .flatMap(r -> first(r, "mainGroup")).map(m -> children(m, "pricingGroupLevelGroup"))
                .orElse(List.of());
        List<String> types = types(pnr);
        if (groups.size() < types.size()) {
            return new Pricing.Failed(MSG_UNREADABLE);
        }
        // The groups answer the passenger groups of the request, in their order.
        List<TypeFare> fares = new ArrayList<>();
        for (int i = 0; i < types.size(); i++) {
            Element info = first(groups.get(i), "fareInfoGroup").orElse(null);
            Element amount = info == null ? null : children(info, "fareAmount").stream().findFirst().orElse(null);
            String unit = info == null ? "" : first(info, "ptcSegment").flatMap(p -> text(p, "unitQualifier"))
                    .orElse("");
            if (amount == null || types.get(i).equals("INF") != unit.equalsIgnoreCase("IN")) {
                return new Pricing.Failed(MSG_UNREADABLE);
            }
            String[] fare = amounts(amount);
            if (!fare[2].equalsIgnoreCase(account.currency())) {
                return new Pricing.Failed(MSG_CURRENCY);
            }
            fares.add(new TypeFare(info, types.get(i), pnr.count(types.get(i)), new BigDecimal(fare[0]),
                    new BigDecimal(fare[1])));
        }
        Element adult = fares.getFirst().group();
        String plating = first(adult, "pricingIndicators").flatMap(p -> text(p, "otherCompany"))
                .orElse(pnr.segments().getFirst().carrier());
        Map<String, Element> flights = flights(adult);
        List<String> texts = children(adult, "textData").stream().flatMap(t -> text(t, "freeText").stream())
                .toList();
        boolean negotiated = texts.stream().anyMatch(t -> t.contains("NEGOTIATED FARES"));
        String fareType = negotiated ? "Negotiated Fare"
                : texts.stream().anyMatch(t -> t.contains("PRIVATE FARES")) ? "Private Fare" : "Published Fare";
        String refundable = texts.stream().anyMatch(t -> t.contains("NON-REFUNDABLE") || t.contains("NON REFUNDABLE"))
                ? "NON-REFUNDABLE" : "REFUNDABLE";

        BigDecimal supplierTotal = sum(fares, TypeFare::total);
        BigDecimal supplierTaxes = sum(fares, TypeFare::taxes);
        BigDecimal base = SupplierAmounts.convert(supplierTotal.subtract(supplierTaxes), request.rate());
        BigDecimal taxes = SupplierAmounts.convert(supplierTaxes, request.rate());
        boolean multiCarrier = pnr.segments().stream().anyMatch(s -> !s.carrier().equalsIgnoreCase(plating)
                || !s.carrier().equalsIgnoreCase(s.operatingCarrier()))
                || pnr.segments().stream().map(Segment::carrier).distinct().count() > 1;
        FlightOffer offer = new FlightOffer(account.supplierName(), null, account.credentialId(), refundable,
                journeys(pnr, fares, flights, plating, fareType), paxFares(fares, request.rate()),
                new FlightOffer.Price(base, taxes, base.add(taxes), request.currency(), supplierTotal,
                        account.currency(), request.rate()), null, null, multiCarrier, false, null, null);
        List<String> fareBases = pnr.segments().stream().map(s -> flights.get(key(s))).filter(Objects::nonNull)
                .flatMap(e -> first(e, "additionalFareDetails").flatMap(d -> text(d, "rateClass")).stream()).toList();
        Map<String, String> bases = new HashMap<>();
        for (Segment segment : pnr.segments()) {
            Optional.ofNullable(flights.get(key(segment))).flatMap(e -> first(e, "additionalFareDetails"))
                    .flatMap(d -> text(d, "rateClass")).ifPresent(basis -> bases.put(segment.tattoo(), basis));
        }
        return new Pricing.Priced(offer, fareBases, null, negotiated,
                json.writeValueAsString(new AmadeusFare(supplierTotal, plating, bases, negotiated)));
    }

    /** Base, total and currency per traveler, as legacy {@code getFareAndCurrencyMap}. */
    private static String[] amounts(Element fareAmount) {
        List<Element> others = children(fareAmount, "otherMonetaryDetails");
        if (others.size() > 1) {
            String base = "0";
            String total = "0";
            String currency = "";
            for (Element other : others) {
                String qualifier = text(other, "typeQualifier").orElse("");
                if (qualifier.equalsIgnoreCase("E")) {
                    base = text(other, "amount").orElse("0");
                } else if (qualifier.equals("712")) {
                    total = text(other, "amount").orElse("0");
                    currency = text(other, "currency").orElse("");
                }
            }
            return new String[]{base, total, currency};
        }
        return new String[]{first(fareAmount, "monetaryDetails").flatMap(m -> text(m, "amount")).orElse("0"),
                others.stream().findFirst().flatMap(o -> text(o, "amount")).orElse("0"),
                others.stream().findFirst().flatMap(o -> text(o, "currency")).orElse("")};
    }

    private static BigDecimal sum(List<TypeFare> fares, java.util.function.Function<TypeFare, BigDecimal> amount) {
        return fares.stream().map(f -> amount.apply(f).multiply(BigDecimal.valueOf(f.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static PaxType type(TypeFare fare) {
        return switch (fare.type()) {
            case "CHD" -> PaxType.CHD;
            case "INF" -> PaxType.INF;
            default -> PaxType.ADT;
        };
    }

    private static List<FlightOffer.PaxFare> paxFares(List<TypeFare> fares, BigDecimal rate) {
        return fares.stream().map(f -> new FlightOffer.PaxFare(type(f), f.quantity(),
                SupplierAmounts.convert(f.base().multiply(BigDecimal.valueOf(f.quantity())), rate),
                SupplierAmounts.convert(f.taxes().multiply(BigDecimal.valueOf(f.quantity())), rate),
                first(f.group(), "taxesAmount").map(t -> children(t, "taxDetails")).orElse(List.of()).stream()
                        .map(t -> new FlightOffer.TaxItem(text(t, "type").or(() -> text(t, "countryCode")).orElse(""),
                                SupplierAmounts.convert(new BigDecimal(text(t, "rate").orElse("0")), rate)))
                        .toList())).toList();
    }

    /** The segment groups of a fare by {@link #key}. */
    private static Map<String, Element> flights(Element fareInfo) {
        Map<String, Element> flights = new HashMap<>();
        for (Element level : children(fareInfo, "segmentLevelGroup")) {
            first(level, "segmentInformation").ifPresent(info -> flights.putIfAbsent(
                    first(info, "boardPointDetails").flatMap(b -> text(b, "trueLocationId")).orElse("")
                            + first(info, "offpointDetails").flatMap(o -> text(o, "trueLocationId")).orElse("")
                            + text(info, "marketingCompany").orElse("") + text(info, "flightNumber").orElse(""),
                    level));
        }
        return flights;
    }

    private static String key(Segment segment) {
        return segment.origin() + segment.destination() + segment.carrier() + segment.flightNumber();
    }

    private static List<FlightOffer.Journey> journeys(AmadeusPnr pnr, List<TypeFare> fares,
                                                      Map<String, Element> flights, String plating,
                                                      String fareType) {
        return pnr.journeys().stream().map(journey -> {
            List<FlightOffer.Segment> segments = journey.stream().map(s -> {
                String cabin = Optional.ofNullable(flights.get(key(s))).flatMap(e -> first(e, "cabinSegment"))
                        .flatMap(c -> text(c, "option")).map(AmadeusPnrReader::cabin).orElse(s.cabinClass());
                return new FlightOffer.Segment(s.origin(), s.destination(), s.departure(), s.arrival(),
                        s.departureTerminal(), s.arrivalTerminal(), s.flightMinutes(), s.carrier(), s.flightNumber(),
                        s.operatingCarrier(), null, s.equipment(), new FlightOffer.SegmentFare(cabin,
                        s.bookingClass(), null));
            }).toList();
            Segment departing = journey.getFirst();
            List<FlightOffer.Baggage> baggage = fares.stream().map(f -> new FlightOffer.Baggage(type(f),
                    flights(f.group()).entrySet().stream().filter(e -> e.getKey().equals(key(departing)))
                            .map(e -> checkIn(e.getValue())).filter(Objects::nonNull).findFirst().orElse(null),
                    null)).toList();
            return new FlightOffer.Journey(departing.origin(), journey.getLast().destination(), journey.size() - 1,
                    segments.getLast().fare().cabinCode(), plating, segments,
                    new FlightOffer.JourneyFare(null, fareType, null, baggage));
        }).toList();
    }

    /** Legacy texts of the checked baggage allowance. */
    static String checkIn(Element segmentLevel) {
        Optional<Element> details = first(segmentLevel, "baggageAllowance").flatMap(b -> first(b, "baggageDetails"));
        if (details.isEmpty()) {
            return null;
        }
        String allowance = text(details.get(), "freeAllowance").orElse("");
        String code = text(details.get(), "quantityCode").orElse("").toUpperCase(Locale.ROOT);
        return switch (code) {
            case "700" -> "Weight " + allowance + " Kilograms Allowed.";
            case "701" -> "Weight " + allowance + " Pounds Allowed.";
            case "W" -> "Weight " + allowance + " " + (text(details.get(), "unitQualifier").filter("L"::equals)
                    .isPresent() ? "Pounds" : "Kilograms") + " Allowed.";
            case "N" -> "Number " + allowance + " Piece Allowed.";
            default -> code + " " + allowance + " Piece Allowed.";
        };
    }
}
