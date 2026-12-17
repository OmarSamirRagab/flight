package com.odeysys.gds.sabre;

import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.sabre.SabrePnr.Segment;
import com.odeysys.gds.sabre.SabrePnr.Traveler;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.first;

/** Reads a reservation: port of legacy {@code SabreResponseUtil.parseSabrePNR_RetreiveImportPNR}. */
final class SabrePnrReader {

    /** Longest first: "JANEMRS" is not "JANEMR" + "S". */
    private static final List<String> TITLES = List.of("INFANT", "MASTER", "MISS", "MSTR", "MRS", "MS", "MR", "DR");
    private static final DateTimeFormatter SHORT_DATE = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("ddMMM").appendValueReduced(ChronoField.YEAR, 2, 2, LocalDate.now().minusYears(99))
            .toFormatter(Locale.ENGLISH);

    private SabrePnrReader() {
    }

    /** The reservation; empty when the answer has none. */
    static Optional<SabrePnr> read(Document document) {
        return first(document, "Reservation").map(reservation -> new SabrePnr(
                first(reservation, "BookingDetails").map(d -> text(d, "RecordLocator")).orElse(""),
                passengers(reservation).stream().map(p -> traveler(p, reservation)).toList(),
                path(reservation, "PassengerReservation", "Segments", "Segment").stream()
                        .filter(s -> !children(s, "Air").isEmpty()).map(SabrePnrReader::segment).toList(),
                quotes(document)));
    }

    private static List<Element> passengers(Element reservation) {
        return path(reservation, "PassengerReservation", "Passengers", "Passenger");
    }

    /** Every stored quote, whatever flights it is for: all are replaced by the fare that is paid. */
    private static List<String> quotes(Document document) {
        return all(document, "PriceQuoteInfo").stream().flatMap(info -> children(info, "Details").stream())
                .map(details -> details.getAttribute("number")).filter(number -> !number.isBlank()).distinct()
                .toList();
    }

    static ImportedPnr imported(Document document, SabrePnr pnr, String requestedPnr, String state) {
        Element reservation = first(document, "Reservation").orElseThrow();
        List<ImportedPnr.Journey> journeys = pnr.journeys().stream().map(j -> new ImportedPnr.Journey(
                j.getFirst().origin(), j.getLast().destination(), j.getFirst().departure().toLocalDate(),
                j.getFirst().cabinClass())).toList();
        // "DCMS*ABCDEF": the airline's own locator follows the asterisk.
        String airlinePnr = all(reservation, "AirlineRefId").stream().map(Element::getTextContent).map(String::trim)
                .map(ref -> ref.substring(ref.indexOf('*') + 1)).filter(ref -> !ref.isEmpty()).findFirst()
                .orElse(null);
        String office = path(reservation, "POS", "Source").stream().map(s -> s.getAttribute("PseudoCityCode"))
                .filter(code -> !code.isBlank()).findFirst().orElse(null);
        return new ImportedPnr(pnr.locator().isEmpty() ? requestedPnr : pnr.locator(), airlinePnr, office, null, null,
                ticketed(document, pnr), passengers(reservation, pnr), journeys, state);
    }

    /**
     * An e-ticket request for one of the flights, or a ticket that was not voided. The airline's request may come some
     * time after the ticket, so the ticketing lines count too.
     */
    static boolean ticketed(Document document, SabrePnr pnr) {
        Set<String> flights = pnr.segments().stream().map(Segment::id).collect(Collectors.toSet());
        boolean requested = all(document, "OpenReservationElement").stream()
                .filter(e -> children(e, "ServiceRequest").stream()
                        .anyMatch(r -> "TKNE".equalsIgnoreCase(r.getAttribute("code"))))
                .flatMap(e -> children(e, "SegmentAssociation").stream())
                .anyMatch(a -> flights.contains(a.getAttribute("Id")));
        Set<String> issued = new HashSet<>();
        Set<String> voided = new HashSet<>();
        for (Element info : all(document, "TicketingInfo")) {
            for (Element ticket : children(info, "TicketDetails")) {
                ("TV".equalsIgnoreCase(text(ticket, "TransactionIndicator")) ? voided : issued)
                        .add(text(ticket, "TicketNumber"));
            }
        }
        issued.removeAll(voided);
        return requested || !issued.isEmpty();
    }

    // ---------------------------------------------------------------- passengers

    private static Traveler traveler(Element passenger, Element reservation) {
        String type = passenger.getAttribute("passengerType").trim().toUpperCase(Locale.ROOT);
        String code = type.startsWith("INF") || type.equals("INS") ? "INF" : type.startsWith("C") ? "CNN" : "ADT";
        Name name = name(text(passenger, "FirstName"), text(passenger, "LastName"));
        LocalDate birth = birthDate(passenger, code, name, reservation);
        int age = birth != null ? Math.max(0, Period.between(birth, LocalDate.now()).getYears())
                : code.equals("CNN") ? digits(type) : 0;
        return new Traveler(passenger.getAttribute("nameId"), code, code.equals("INF") ? Math.max(1, age) : age,
                name.first(), name.last());
    }

    private static List<ImportedPnr.Passenger> passengers(Element reservation, SabrePnr pnr) {
        List<Element> elements = passengers(reservation);
        List<ImportedPnr.Passenger> passengers = new ArrayList<>();
        boolean leadFound = false;
        for (int i = 0; i < elements.size(); i++) {
            Element element = elements.get(i);
            Traveler traveler = pnr.travelers().get(i);
            boolean lead = !leadFound && traveler.type().equals("ADT");
            leadFound |= lead;
            Name name = name(text(element, "FirstName"), text(element, "LastName"));
            Integer adult = traveler.type().equals("INF") ? adultOf(name, elements, pnr, i) : null;
            Optional<Element> document = document(element, false)
                    .or(() -> adult == null ? Optional.empty() : document(elements.get(adult - 1), true));
            Optional<Element> passport = document.filter(d -> "P".equalsIgnoreCase(text(d, "DocumentType")));
            String gender = document.map(d -> text(d, "Gender")).orElse("");
            passengers.add(new ImportedPnr.Passenger(type(traveler), name.title(), name.first(), name.last(),
                    gender.isEmpty() ? null : gender.toUpperCase(Locale.ROOT).startsWith("F"),
                    birthDate(element, traveler.type(), name, reservation), traveler.age(), lead, adult,
                    lead ? email(reservation) : null, lead ? phone(reservation) : null,
                    passport.map(d -> text(d, "DocumentNumber")).filter(t -> !t.isEmpty()).orElse(null),
                    passport.map(d -> date(text(d, "DocumentExpirationDate"))).orElse(null),
                    passport.map(d -> text(d, "DocumentNationalityCountry")).filter(t -> !t.isEmpty()).orElse(null)));
        }
        return passengers;
    }

    static PaxType type(Traveler traveler) {
        return switch (traveler.type()) {
            case "CNN" -> PaxType.CHD;
            case "INF" -> PaxType.INF;
            default -> PaxType.ADT;
        };
    }

    /** The travel document of a passenger; an infant's may stand with its adult, marked by the gender MI or FI. */
    private static Optional<Element> document(Element passenger, boolean infant) {
        return path(passenger, "SpecialRequests", "APISRequest", "DOCSEntry").stream()
                .filter(d -> text(d, "Gender").toUpperCase(Locale.ROOT).endsWith("I") == infant
                        || passenger.getAttribute("passengerType").toUpperCase(Locale.ROOT).startsWith("IN"))
                .findFirst();
    }

    private static LocalDate birthDate(Element passenger, String type, Name name, Element reservation) {
        LocalDate birth = document(passenger, false).map(d -> date(text(d, "DateOfBirth")))
                .orElseGet(() -> path(passenger, "SpecialRequests", "ChildRequest").stream()
                        .map(c -> date(text(c, "DateOfBirth"))).findFirst().orElse(null));
        if (birth != null || !type.equals("INF")) {
            return birth;
        }
        // "/DOE/BABYMSTR/01MAR26" with the adult.
        return passengers(reservation).stream().flatMap(p -> infants(p).stream())
                .filter(i -> letters(i[0] + i[1]).startsWith(letters(name.last() + name.first()))).findFirst()
                .filter(i -> i.length > 2).map(i -> date(i[2])).orElse(null);
    }

    /** The infants an adult carries: last name, first name, birth date. */
    private static List<String[]> infants(Element adult) {
        return path(adult, "SpecialRequests", "GenericSpecialRequest").stream()
                .filter(r -> "INFT".equalsIgnoreCase(text(r, "Code"))).map(r -> text(r, "FreeText"))
                .map(t -> (t.startsWith("/") ? t.substring(1) : t).split("/")).filter(parts -> parts.length > 1)
                .toList();
    }

    /** The adult whose INFT request names the infant, else the next adult marked to carry one. */
    private static Integer adultOf(Name infant, List<Element> elements, SabrePnr pnr, int position) {
        List<Integer> carriers = new ArrayList<>();
        List<Integer> adults = new ArrayList<>();
        for (int i = 0; i < elements.size(); i++) {
            if (!pnr.travelers().get(i).type().equals("ADT")) {
                continue;
            }
            adults.add(i + 1);
            if ("true".equalsIgnoreCase(elements.get(i).getAttribute("withInfant"))) {
                carriers.add(i + 1);
            }
            if (infants(elements.get(i)).stream().anyMatch(n -> letters(n[0] + n[1])
                    .startsWith(letters(infant.last() + infant.first())))) {
                return i + 1;
            }
        }
        List<Integer> candidates = carriers.isEmpty() ? adults : carriers;
        int place = (int) pnr.travelers().subList(0, position).stream().filter(t -> t.type().equals("INF")).count();
        return candidates.isEmpty() ? null : candidates.get(Math.min(place, candidates.size() - 1));
    }

    record Name(String title, String first, String last) {
    }

    /** Sabre writes the title after the first name, with or without a space ("JOHN MR", "JOHNMR"). */
    static Name name(String firstName, String lastName) {
        String first = firstName.trim().toUpperCase(Locale.ROOT);
        String last = lastName.trim().toUpperCase(Locale.ROOT);
        int space = first.lastIndexOf(' ');
        if (space > 0) {
            return TITLES.contains(first.substring(space + 1))
                    ? new Name(title(first.substring(space + 1)), first.substring(0, space).trim(), last)
                    : new Name("", first, last);
        }
        return TITLES.stream().filter(t -> !t.equals("DR") && first.endsWith(t) && first.length() > t.length())
                .findFirst().map(t -> new Name(title(t), first.substring(0, first.length() - t.length()), last))
                .orElse(new Name("", first, last));
    }

    private static String title(String title) {
        return title.equals("MASTER") ? "MSTR" : title;
    }

    private static String phone(Element reservation) {
        return path(reservation, "PhoneNumbers", "PhoneNumber").stream().map(p -> text(p, "Number"))
                .map(n -> n.contains("-") ? n.substring(0, n.indexOf('-')) : n).filter(n -> !n.isBlank()).findFirst()
                .orElse(null);
    }

    private static String email(Element reservation) {
        return all(reservation, "OpenReservationElement").stream()
                .filter(e -> "PSG_DETAILS_MAIL".equalsIgnoreCase(e.getAttribute("type")))
                .flatMap(e -> children(e, "Email").stream()).map(e -> text(e, "Address"))
                .filter(a -> !a.isEmpty()).map(a -> a.toLowerCase(Locale.ROOT)).findFirst().orElse(null);
    }

    private static String letters(String value) {
        return value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private static int digits(String type) {
        String digits = type.replaceAll("\\D", "");
        return digits.isEmpty() ? 0 : Integer.parseInt(digits);
    }

    private static LocalDate date(String value) {
        try {
            return value.length() >= 10 ? LocalDate.parse(value.substring(0, 10)) : LocalDate.parse(value, SHORT_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- flights

    private static Segment segment(Element segment) {
        Element air = children(segment, "Air").getFirst();
        Optional<Element> marriage = children(air, "MarriageGrp").stream().findFirst();
        String group = marriage.map(m -> text(m, "Group")).orElse("0");
        boolean married = !group.isEmpty() && !group.equals("0")
                && !"0".equals(marriage.map(m -> text(m, "Sequence")).orElse("0"));
        LocalDateTime departure = LocalDateTime.parse(text(air, "DepartureDateTime").substring(0, 19));
        LocalDateTime arrival = LocalDateTime.parse(text(air, "ArrivalDateTime").substring(0, 19));
        String carrier = text(air, "MarketingAirlineCode");
        String operating = text(air, "OperatingAirlineCode");
        int minutes = path(segment, "Product", "ProductDetails", "Air").stream()
                .map(p -> digits(text(p, "ElapsedTime"))).findFirst().orElse(0);
        return new Segment(segment.getAttribute("sequence").trim(), segment.getAttribute("id").trim(),
                married ? group : "", carrier, text(air, "MarketingFlightNumber"), text(air, "DepartureAirport"),
                text(air, "ArrivalAirport"), departure, arrival, text(air, "ClassOfService"),
                cabin(children(air, "Cabin").stream().findFirst().map(c -> c.getAttribute("Code")).orElse("")),
                text(air, "ActionCode"), minutes > 0 ? minutes
                : (int) Math.max(0, Duration.between(departure, arrival).toMinutes()),
                text(air, "DepartureTerminalCode"), text(air, "ArrivalTerminalCode"), text(air, "EquipmentType"),
                operating.isEmpty() ? carrier : operating,
                text(air, "OperatingFlightNumber").isEmpty() ? null : text(air, "OperatingFlightNumber"));
    }

    static String cabin(String code) {
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "Y" -> "ECONOMY";
            case "F" -> "FIRST CLASS";
            case "C" -> "BUSINESS";
            case "" -> "";
            default -> "PREMIUM ECONOMY";
        };
    }

    // ---------------------------------------------------------------- xml

    /** The elements at the end of this path of direct children. */
    static List<Element> path(Element from, String... names) {
        List<Element> elements = List.of(from);
        for (String name : names) {
            elements = elements.stream().flatMap(e -> children(e, name).stream()).toList();
        }
        return elements;
    }

    /** The text of a direct child, "" when there is none. */
    static String text(Element parent, String child) {
        return children(parent, child).stream().findFirst().map(Element::getTextContent).map(String::trim).orElse("");
    }
}
