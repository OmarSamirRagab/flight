package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.galileo.GalileoSoap;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.Segment;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.StoredFare;
import com.odeysys.gds.galileo.importpnr.GalileoPnr.Traveler;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.odeysys.gds.galileo.GalileoSoap.all;
import static com.odeysys.gds.galileo.GalileoSoap.children;
import static com.odeysys.gds.galileo.GalileoSoap.first;

/**
 * Reads a universal record: port of legacy {@code GalileoResponseUtil.parsePNR_RetreiveImportPNR},
 * {@code getPassengerList} and {@code getFlightLegs}.
 */
final class GalileoPnrReader {

    /** Segment attributes the pricing request repeats. */
    private static final List<String> EXTRA = List.of("ProviderCode", "Distance", "ChangeOfPlane", "ParticipantLevel",
            "LinkAvailability", "PolledAvailabilityOption", "OptionalServicesIndicator", "AvailabilitySource",
            "AvailabilityDisplayType");
    private static final Set<String> TITLES = Set.of("MR", "MRS", "MS", "MISS", "MSTR", "INFANT", "DR");
    /** Name remark of a child: "P-C08". */
    private static final Pattern CHILD_REMARK = Pattern.compile("P-C(\\d+)");
    /** Two-digit years: the last 99 years for a birth date, the next ones for an expiry date. */
    private static final DateTimeFormatter BIRTH = ddMMMyy(LocalDate.now().minusYears(99));
    private static final DateTimeFormatter EXPIRY = ddMMMyy(LocalDate.now().minusYears(20));

    private GalileoPnrReader() {
    }

    private static DateTimeFormatter ddMMMyy(LocalDate firstYear) {
        return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("ddMMM")
                .appendValueReduced(ChronoField.YEAR, 2, 2, firstYear).toFormatter(Locale.ENGLISH);
    }

    /** The record of an import or modify answer; empty when there is none or it has no flights. */
    static Optional<GalileoPnr> read(Document document) {
        Element record = first(document, "UniversalRecord").orElse(null);
        Element reservation = record == null ? null : children(record, "AirReservation").stream().findFirst()
                .orElse(null);
        if (reservation == null) {
            return Optional.empty();
        }
        List<Element> fares = children(reservation, "AirPricingInfo");
        Map<String, Element> pricedAs = new HashMap<>();
        fares.forEach(fare -> children(fare, "PassengerType")
                .forEach(type -> pricedAs.putIfAbsent(type.getAttribute("BookingTravelerRef"), type)));
        List<Traveler> travelers = children(record, "BookingTraveler").stream()
                .map(traveler -> traveler(traveler, pricedAs.get(traveler.getAttribute("Key")))).toList();
        return Optional.of(new GalileoPnr(record.getAttribute("LocatorCode"), reservation.getAttribute("LocatorCode"),
                provider(record).map(p -> p.getAttribute("LocatorCode")).orElse(""),
                number(record.getAttribute("Version")), travelers,
                children(reservation, "AirSegment").stream().map(GalileoPnrReader::segment).toList(),
                fares.stream().filter(fare -> !fare.getAttribute("Key").isBlank()).map(GalileoPnrReader::fare)
                        .toList()));
    }

    private static Optional<Element> provider(Element record) {
        return children(record, "ProviderReservationInfo").stream().findFirst();
    }

    /** The neutral PNR of an import answer. */
    static ImportedPnr imported(Document document, GalileoPnr pnr, String requestedPnr, String state) {
        Element record = first(document, "UniversalRecord").orElseThrow();
        Element reservation = children(record, "AirReservation").getFirst();
        Optional<Element> provider = provider(record);
        String airlinePnr = children(reservation, "SupplierLocator").stream().findFirst()
                .map(l -> l.getAttribute("SupplierLocatorCode")).filter(l -> !l.isBlank()).orElse(null);
        List<ImportedPnr.Journey> journeys = pnr.journeys().stream().map(j -> new ImportedPnr.Journey(
                j.getFirst().origin(), j.getLast().destination(), j.getFirst().departs().toLocalDate(),
                j.getFirst().cabinClass())).toList();
        return new ImportedPnr(pnr.providerLocator().isBlank() ? requestedPnr : pnr.providerLocator(), airlinePnr,
                provider.map(p -> p.getAttribute("OwningPCC")).filter(o -> !o.isBlank()).orElse(null),
                pnr.recordLocator(), pnr.reservationLocator(), ticketed(reservation, pnr),
                passengers(children(record, "BookingTraveler"), pnr), journeys, state);
    }

    /** A ticket of a fare the record still stores, or one that names no fare. */
    static boolean ticketed(Document document, GalileoPnr pnr) {
        return first(document, "AirReservation").filter(reservation -> ticketed(reservation, pnr)).isPresent();
    }

    private static boolean ticketed(Element reservation, GalileoPnr pnr) {
        Set<String> stored = pnr.fares().stream().map(StoredFare::key).collect(Collectors.toSet());
        return children(reservation, "DocumentInfo").stream().flatMap(d -> children(d, "TicketInfo").stream())
                .map(t -> t.getAttribute("AirPricingInfoRef")).anyMatch(ref -> ref.isBlank() || stored.contains(ref));
    }

    // ---------------------------------------------------------------- travelers

    private static Traveler traveler(Element traveler, Element pricedAs) {
        String type = traveler.getAttribute("TravelerType");
        int age = number(traveler.getAttribute("Age"));
        if (type.isBlank()) {
            // Agents mark a child in the name remark when the record has no type.
            Matcher child = CHILD_REMARK.matcher(children(traveler, "NameRemark").stream()
                    .map(Element::getTextContent).collect(Collectors.joining(" ")));
            boolean isChild = child.find();
            type = isChild ? "CNN" : "ADT";
            age = isChild ? Integer.parseInt(child.group(1)) : age;
        }
        if (pricedAs != null) {
            type = pricedAs.getAttribute("Code").isBlank() ? type : pricedAs.getAttribute("Code");
            age = pricedAs.getAttribute("Age").isBlank() ? age : number(pricedAs.getAttribute("Age"));
        }
        type = switch (paxType(type)) {
            case ADT -> "ADT";
            case CHD -> "CNN";
            case INF -> "INF";
        };
        if (age == 0) {
            age = docs(traveler).map(Docs::birthDate).or(() -> Optional.ofNullable(date(traveler.getAttribute("DOB"))))
                    .map(birth -> Math.max(0, Period.between(birth, LocalDate.now()).getYears())).orElse(0);
        }
        if (type.equals("INF")) {
            age = Math.max(1, age);
        }
        Name name = name(traveler);
        return new Traveler(traveler.getAttribute("Key"), type, age, name.first(), name.last());
    }

    static PaxType paxType(String code) {
        return switch (code.toUpperCase(Locale.ROOT)) {
            case "CNN", "CHD" -> PaxType.CHD;
            case "INF" -> PaxType.INF;
            default -> PaxType.ADT;
        };
    }

    private static List<ImportedPnr.Passenger> passengers(List<Element> elements, GalileoPnr pnr) {
        List<ImportedPnr.Passenger> passengers = new ArrayList<>();
        int lead = -1;
        for (int i = 0; i < elements.size(); i++) {
            if (lead < 0 && pnr.travelers().get(i).type().equals("ADT")) {
                lead = i;
            }
        }
        for (int i = 0; i < elements.size(); i++) {
            Element element = elements.get(i);
            Traveler traveler = pnr.travelers().get(i);
            Optional<Docs> docs = docs(element);
            LocalDate birth = docs.map(Docs::birthDate).orElse(date(element.getAttribute("DOB")));
            String gender = docs.map(Docs::gender).filter(g -> !g.isBlank()).orElse(element.getAttribute("Gender"));
            passengers.add(new ImportedPnr.Passenger(paxType(traveler.type()), name(element).title(),
                    traveler.firstName(), traveler.lastName(),
                    gender.isBlank() ? null : gender.toUpperCase(Locale.ROOT).startsWith("F"), birth, traveler.age(),
                    i == lead, traveler.type().equals("INF") ? adultOf(traveler, elements, pnr) : null,
                    children(element, "Email").stream().findFirst().map(e -> text(e.getAttribute("EmailID")))
                            .orElse(null),
                    children(element, "PhoneNumber").stream().findFirst().map(p -> text(p.getAttribute("Number")))
                            .orElse(null),
                    docs.map(Docs::number).orElse(null), docs.map(Docs::expiry).orElse(null),
                    docs.map(Docs::nationality).orElse(null)));
        }
        return passengers;
    }

    /** The adult whose INFT request names the infant ("DOE/JANEMISS 01JAN26"), else the adult at its place. */
    private static Integer adultOf(Traveler infant, List<Element> elements, GalileoPnr pnr) {
        String name = letters(infant.lastName() + infant.firstName());
        List<Integer> adults = new ArrayList<>();
        int place = -1;
        int infants = 0;
        for (int i = 0; i < elements.size(); i++) {
            Traveler traveler = pnr.travelers().get(i);
            if (traveler == infant) {
                place = infants;
            }
            if (traveler.type().equals("INF")) {
                infants++;
            } else if (traveler.type().equals("ADT")) {
                adults.add(i + 1);
                if (ssr(elements.get(i), "INFT").stream().anyMatch(t -> letters(t).contains(name))) {
                    return i + 1;
                }
            }
        }
        return adults.isEmpty() ? null : adults.get(Math.min(Math.max(place, 0), adults.size() - 1));
    }

    private static String letters(String value) {
        return value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private record Name(String title, String first, String last) {
    }

    /** Without a prefix the title is the last word of the first name ("JOHN MR"). */
    private static Name name(Element traveler) {
        Element name = children(traveler, "BookingTravelerName").getFirst();
        String first = name.getAttribute("First").trim();
        String last = name.getAttribute("Last").trim();
        if (!name.getAttribute("Prefix").isBlank()) {
            return new Name(name.getAttribute("Prefix").trim(), first, last);
        }
        int space = first.lastIndexOf(' ');
        String word = first.substring(space + 1);
        return space > 0 && TITLES.contains(word.toUpperCase(Locale.ROOT))
                ? new Name(word, first.substring(0, space).trim(), last) : new Name("", first, last);
    }

    /** "DOE/JOHN", without the title. */
    static String fullName(Element traveler) {
        Name name = name(traveler);
        return (name.last() + '/' + name.first()).toUpperCase(Locale.ROOT);
    }

    private static List<String> ssr(Element traveler, String type) {
        return children(traveler, "SSR").stream().filter(s -> type.equalsIgnoreCase(s.getAttribute("Type")))
                .map(s -> s.getAttribute("FreeText")).toList();
    }

    private record Docs(String number, String nationality, LocalDate birthDate, String gender, LocalDate expiry) {
    }

    /** Passport request: "P/EG/A123/EG/01JAN90/M/01JAN30/DOE/JOHN". */
    private static Optional<Docs> docs(Element traveler) {
        for (String text : ssr(traveler, "DOCS")) {
            String[] parts = text.split("/", -1);
            if (parts.length > 6) {
                return Optional.of(new Docs(text(parts[2]), text(parts[3]), date(parts[4], BIRTH), parts[5].trim(),
                        date(parts[6], EXPIRY)));
            }
        }
        return Optional.empty();
    }

    private static LocalDate date(String value, DateTimeFormatter format) {
        try {
            return LocalDate.parse(value.trim(), format);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalDate date(String value) {
        return value.length() < 10 ? null : date(value.substring(0, 10), DateTimeFormatter.ISO_LOCAL_DATE);
    }

    // ---------------------------------------------------------------- flights and fares

    private static Segment segment(Element s) {
        Optional<Element> first = children(s, "FlightDetails").stream().findFirst();
        Optional<Element> last = children(s, "FlightDetails").stream().reduce((a, b) -> b);
        Optional<Element> codeshare = children(s, "CodeshareInfo").stream().findFirst();
        String carrier = s.getAttribute("Carrier");
        Map<String, String> extra = new LinkedHashMap<>();
        EXTRA.stream().filter(name -> !s.getAttribute(name).isBlank())
                .forEach(name -> extra.put(name, s.getAttribute(name)));
        String minutes = s.getAttribute("FlightTime").isBlank()
                ? first.map(d -> d.getAttribute("FlightTime")).orElse("") : s.getAttribute("FlightTime");
        return new Segment(s.getAttribute("Key"), s.getAttribute("Group"), carrier, s.getAttribute("FlightNumber"),
                s.getAttribute("Origin"), s.getAttribute("Destination"), s.getAttribute("DepartureTime"),
                s.getAttribute("ArrivalTime"), s.getAttribute("CabinClass"), s.getAttribute("ClassOfService"),
                s.getAttribute("Status"), number(minutes),
                first.map(d -> d.getAttribute("OriginTerminal")).orElse(""),
                last.map(d -> d.getAttribute("DestinationTerminal")).orElse(""),
                last.map(d -> d.getAttribute("Equipment")).filter(e -> !e.isBlank())
                        .orElse(s.getAttribute("Equipment")),
                codeshare.map(c -> c.getAttribute("OperatingCarrier")).filter(c -> !c.isBlank()).orElse(carrier),
                codeshare.map(c -> c.getAttribute("OperatingFlightNumber")).filter(n -> !n.isBlank()).orElse(null),
                extra);
    }

    private static StoredFare fare(Element fare) {
        List<Element> types = children(fare, "PassengerType");
        String type = types.isEmpty() ? "" : types.getFirst().getAttribute("Code");
        return new StoredFare(fare.getAttribute("Key"), number(fare.getAttribute("AirPricingInfoGroup")),
                types.isEmpty() ? "" : types.getFirst().getAttribute("BookingTravelerRef"), types.size(),
                fare.getAttribute("TotalPrice"), fare.getAttribute("PricingMethod"), type,
                all(fare, "FareInfo").stream().map(f -> f.getAttribute("FareBasis")).filter(b -> !b.isBlank())
                        .toList());
    }

    static int number(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String text(String value) {
        return value.isBlank() ? null : value.trim();
    }
}
