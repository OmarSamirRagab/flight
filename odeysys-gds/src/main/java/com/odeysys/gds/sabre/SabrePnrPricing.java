package com.odeysys.gds.sabre;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SupplierAmounts;
import com.odeysys.gds.sabre.SabrePnr.Segment;
import com.odeysys.gds.sabre.SabrePnr.Traveler;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.escape;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.sabre.SabrePnrReader.path;
import static com.odeysys.gds.sabre.SabrePnrReader.text;

/**
 * Prices the open PNR of a session without storing anything: port of legacy
 * {@code SabreRequestUtil.getStatefulAirPriceImportPNRRQ} and
 * {@code SabreResponseUtil.parseStatefulAirPriceResponseImportPNR}.
 */
final class SabrePnrPricing {

    static final String MSG_CURRENCY = "Sabre priced this PNR in another currency than the credential's.";
    static final String MSG_UNREADABLE = "Response not Available";

    private SabrePnrPricing() {
    }

    // ---------------------------------------------------------------- request

    static String request(SabrePnr pnr) {
        StringBuilder xml = new StringBuilder("<ns:OTA_AirPriceRQ ReturnHostCommand=\"false\" Version=\"2.17.0\">"
                + "<ns:PriceRequestInformation><ns:OptionalQualifiers><ns:PricingQualifiers><ns:ItineraryOptions>");
        pnr.segments().forEach(s -> xml.append("<ns:SegmentSelect Number=\"").append(escape(s.sequence()))
                .append("\"/>"));
        xml.append("</ns:ItineraryOptions>").append(travelers(pnr, "ns:"));
        return xml.append("</ns:PricingQualifiers></ns:OptionalQualifiers></ns:PriceRequestInformation>"
                + "</ns:OTA_AirPriceRQ>").toString();
    }

    /** Names, then passenger types: adults first, the others in the order of the PNR. */
    static String travelers(SabrePnr pnr, String prefix) {
        Set<String> types = new LinkedHashSet<>(List.of("ADT"));
        pnr.travelers().forEach(t -> types.add(t.type()));
        StringBuilder xml = new StringBuilder();
        for (String type : types) {
            pnr.travelers().stream().filter(t -> t.type().equals(type)).map(Traveler::nameNumber).forEach(name ->
                    xml.append('<').append(prefix).append("NameSelect NameNumber=\"").append(escape(name))
                            .append("\"/>"));
        }
        for (String type : types) {
            if (pnr.count(type) > 0) {
                xml.append('<').append(prefix).append("PassengerType Code=\"").append(type).append("\" Quantity=\"")
                        .append(pnr.count(type)).append("\"/>");
            }
        }
        return xml.toString();
    }

    // ---------------------------------------------------------------- answer

    /** @param document a complete answer */
    static Pricing read(Document document, SupplierAccount account, SabrePnr pnr, PriceRequest request,
                        JsonMapper json) {
        Element quote = first(document, "OTA_AirPriceRS").flatMap(rs -> children(rs, "PriceQuote").stream().findFirst())
                .orElse(null);
        Element itinerary = quote == null ? null : children(quote, "PricedItinerary").stream().findFirst()
                .orElse(null);
        if (itinerary == null) {
            return new Pricing.Failed(MSG_UNREADABLE);
        }
        if (!itinerary.getAttribute("CurrencyCode").equalsIgnoreCase(account.currency())) {
            return new Pricing.Failed(MSG_CURRENCY);
        }
        List<TypeFare> fares = children(itinerary, "AirItineraryPricingInfo").stream()
                .map(info -> typeFare(info, account.currency())).toList();
        for (String type : List.of("ADT", "CNN", "INF")) {
            if (fares.stream().filter(f -> f.type().equals(type)).mapToInt(TypeFare::quantity).sum()
                    != pnr.count(type)) {
                return new Pricing.Failed(MSG_UNREADABLE);
            }
        }
        Element adult = fares.stream().filter(f -> f.type().equals("ADT")).findFirst().orElseThrow().element();
        String plating = path(quote, "MiscInformation", "ValidatingCarrier", "Ticket").stream()
                .map(t -> t.getAttribute("CarrierCode")).filter(c -> !c.isBlank()).findFirst()
                .orElse(pnr.segments().getFirst().carrier());
        String corporateCode = path(adult, "PTC_FareBreakdown", "FareBasis").stream()
                .map(b -> b.getAttribute("CorporateID").trim()).filter(c -> !c.isEmpty()).findFirst().orElse(null);
        Map<String, Element> breakdown = breakdown(adult);

        BigDecimal supplierTotal = sum(fares, TypeFare::total);
        BigDecimal supplierTaxes = sum(fares, TypeFare::taxes);
        BigDecimal base = SupplierAmounts.convert(supplierTotal.subtract(supplierTaxes), request.rate());
        BigDecimal taxes = SupplierAmounts.convert(supplierTaxes, request.rate());
        FlightOffer offer = new FlightOffer(account.supplierName(), null, account.credentialId(), refundable(adult),
                journeys(pnr, fares, breakdown, plating, corporateCode), paxFares(fares, request.rate()),
                new FlightOffer.Price(base, taxes, base.add(taxes), request.currency(), supplierTotal,
                        account.currency(), request.rate()), null, null,
                pnr.segments().stream().anyMatch(s -> !s.carrier().equalsIgnoreCase(plating)
                        || !s.carrier().equalsIgnoreCase(s.operatingCarrier())), false, null, null);
        List<String> fareBases = pnr.segments().stream().map(s -> breakdown.get(key(s))).filter(Objects::nonNull)
                .flatMap(e -> children(e, "FareBasis").stream()).map(b -> b.getAttribute("Code"))
                .filter(c -> !c.isBlank()).toList();
        return new Pricing.Priced(offer, fareBases, corporateCode, false,
                json.writeValueAsString(new SabreFare(supplierTotal, corporateCode, plating)));
    }

    /** @param total and @param taxes of one traveler */
    private record TypeFare(Element element, String type, int quantity, BigDecimal total, BigDecimal taxes) {
    }

    private static TypeFare typeFare(Element info, String currency) {
        Element type = children(info, "PassengerTypeQuantity").getFirst();
        Element totals = children(info, "ItinTotalFare").getFirst();
        Element total = children(totals, "TotalFare").getFirst();
        if (!total.getAttribute("CurrencyCode").equalsIgnoreCase(currency)) {
            throw new IllegalArgumentException("a fare is not in " + currency);
        }
        String code = type.getAttribute("Code").toUpperCase(java.util.Locale.ROOT);
        // A child may come back by its age ("C08").
        return new TypeFare(info, code.startsWith("C") ? "CNN" : code, Integer.parseInt(type.getAttribute("Quantity")
                .trim()), new BigDecimal(total.getAttribute("Amount")), children(totals, "Taxes").stream()
                .map(t -> t.getAttribute("TotalAmount")).filter(a -> !a.isBlank()).map(BigDecimal::new).findFirst()
                .orElse(BigDecimal.ZERO));
    }

    private static BigDecimal sum(List<TypeFare> fares, java.util.function.Function<TypeFare, BigDecimal> amount) {
        return fares.stream().map(f -> amount.apply(f).multiply(BigDecimal.valueOf(f.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static List<FlightOffer.PaxFare> paxFares(List<TypeFare> fares, BigDecimal rate) {
        List<FlightOffer.PaxFare> paxFares = new ArrayList<>();
        for (PaxType type : PaxType.values()) {
            List<TypeFare> ofType = fares.stream().filter(f -> type(f) == type).toList();
            if (ofType.isEmpty()) {
                continue;
            }
            BigDecimal taxes = sum(ofType, TypeFare::taxes);
            paxFares.add(new FlightOffer.PaxFare(type, ofType.stream().mapToInt(TypeFare::quantity).sum(),
                    SupplierAmounts.convert(sum(ofType, TypeFare::total).subtract(taxes), rate),
                    SupplierAmounts.convert(taxes, rate),
                    path(ofType.getFirst().element(), "ItinTotalFare", "Taxes", "Tax").stream()
                            .map(t -> new FlightOffer.TaxItem(t.getAttribute("TaxCode"),
                                    SupplierAmounts.convert(new BigDecimal(t.getAttribute("Amount")), rate)))
                            .toList()));
        }
        return paxFares;
    }

    private static PaxType type(TypeFare fare) {
        return switch (fare.type()) {
            case "CNN" -> PaxType.CHD;
            case "INF" -> PaxType.INF;
            default -> PaxType.ADT;
        };
    }

    /** Fare basis and cabin per flight, by {@link #key}. */
    private static Map<String, Element> breakdown(Element adult) {
        Map<String, Element> flights = new HashMap<>();
        for (Element flight : children(adult, "FareCalculationBreakdown")) {
            children(flight, "Departure").forEach(d -> flights.putIfAbsent(d.getAttribute("AirportCode")
                    + d.getAttribute("ArrivalAirportCode") + d.getAttribute("AirlineCode"), flight));
        }
        return flights;
    }

    private static String key(Segment segment) {
        return segment.origin() + segment.destination() + segment.carrier();
    }

    private static List<FlightOffer.Journey> journeys(SabrePnr pnr, List<TypeFare> fares,
                                                      Map<String, Element> breakdown, String plating,
                                                      String corporateCode) {
        return pnr.journeys().stream().map(flights -> {
            List<FlightOffer.Segment> segments = flights.stream().map(s -> {
                String cabin = Optional.ofNullable(breakdown.get(key(s)))
                        .flatMap(e -> children(e, "FareBasis").stream().findFirst()).map(b -> b.getAttribute("Cabin"))
                        .filter(c -> !c.isBlank()).map(SabrePnrReader::cabin).orElse(s.cabinClass());
                return new FlightOffer.Segment(s.origin(), s.destination(), s.departure(), s.arrival(),
                        s.departureTerminal(), s.arrivalTerminal(), s.flightMinutes(), s.carrier(), s.flightNumber(),
                        s.operatingCarrier(), s.operatingFlightNumber(), s.equipment(),
                        new FlightOffer.SegmentFare(cabin, s.bookingClass(), null));
            }).toList();
            String origin = flights.getFirst().origin();
            String destination = flights.getLast().destination();
            List<FlightOffer.Baggage> baggage = new ArrayList<>();
            for (TypeFare fare : fares) {
                if (baggage.stream().noneMatch(b -> b.paxType() == type(fare))) {
                    baggage.add(new FlightOffer.Baggage(type(fare), checkIn(fare.element(), origin, destination),
                            null));
                }
            }
            return new FlightOffer.Journey(origin, destination, flights.size() - 1,
                    segments.getLast().fare().cabinCode(), plating, segments, new FlightOffer.JourneyFare(null,
                    corporateCode == null ? "Published Fare" : "Corporate Fare", null, baggage));
        }).toList();
    }

    /** Legacy texts; provision type A is the checked allowance. */
    private static String checkIn(Element fare, String origin, String destination) {
        for (Element provision : children(fare, "BaggageProvisions")) {
            if (!"A".equalsIgnoreCase(text(provision, "ProvisionType"))
                    || !serves(provision, "OriginLocation", origin)
                    || !serves(provision, "DestinationLocation", destination)) {
                continue;
            }
            String pieces = text(provision, "NumPiecesBDI").isEmpty() ? text(provision, "NumPiecesITR")
                    : text(provision, "NumPiecesBDI");
            if (!pieces.isEmpty()) {
                return "Number " + pieces + " Pieces Allowed";
            }
            return text(provision, "WeightLimit").isEmpty() ? null
                    : "Weight " + text(provision, "WeightLimit") + " KG Allowed";
        }
        return null;
    }

    private static boolean serves(Element provision, String end, String airport) {
        return path(provision, "Associations", end).stream()
                .anyMatch(l -> airport.equalsIgnoreCase(l.getAttribute("LocationCode")));
    }

    /** "O" means a fare without refund; null when Sabre does not say. */
    private static String refundable(Element adult) {
        return children(adult, "ItinTotalFare").stream().map(t -> t.getAttribute("NonRefundableInd"))
                .filter(i -> !i.isBlank()).findFirst()
                .map(i -> i.equalsIgnoreCase("O") ? "NON-REFUNDABLE" : "REFUNDABLE").orElse(null);
    }
}
