package com.odeysys.gds.amadeus;

import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.amadeus.AmadeusPnr.Segment;
import com.odeysys.gds.amadeus.AmadeusPnr.Traveler;
import org.w3c.dom.Element;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.first;

/** Reads a {@code PNR_Reply}: port of legacy {@code AmadeusResponseUtil.parseAmadeusPNR_RetreiveImportPNR}. */
final class AmadeusPnrReader {

    static final String MSG_UNCONFIRMED = "Please make sure that all flight segments are confirmed by the airline.";
    static final String MSG_MISMATCH = "Some passenger information does not match the details on the ticket.";

    /** Statuses legacy accepts for an import. */
    private static final Set<String> CONFIRMED = Set.of("HK", "HN", "NN");
    /** Longest first: "JANEMRS" is not "JANEMR" + "S". */
    private static final List<String> TITLES = List.of("INFANT", "MISS", "MSTR", "MRS", "MS", "MR", "DR");
    private static final List<String> ORDER = List.of("ADT", "CHD", "INF");
    private static final DateTimeFormatter SHORT_DATE = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("ddMMM").appendValueReduced(ChronoField.YEAR, 2, 2, LocalDate.now().minusYears(99))
            .toFormatter(Locale.ENGLISH);
    /** An expiry date lies at most 50 years back. */
    private static final DateTimeFormatter EXPIRY_DATE = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("ddMMM").appendValueReduced(ChronoField.YEAR, 2, 2, LocalDate.now().minusYears(50))
            .toFormatter(Locale.ENGLISH);
    /** A travel date is never a century back. */
    private static final DateTimeFormatter TRAVEL_DATE = DateTimeFormatter.ofPattern("ddMMuu");
    private static final DateTimeFormatter BIRTH_DATE = new DateTimeFormatterBuilder().appendPattern("ddMM")
            .appendValueReduced(ChronoField.YEAR, 2, 2, LocalDate.now().minusYears(99)).toFormatter();

    private AmadeusPnrReader() {
    }

    sealed interface Read {

        record Pnr(AmadeusPnr pnr, ImportedPnr imported) implements Read {}

        /** @param message for the agent */
        record Refused(String message) implements Read {}
    }

    /** The flights and people of the PNR, to see whether it changed; empty without a PNR. */
    static Optional<AmadeusPnr> read(Element reply) {
        return AmadeusPnrReply.controlNumber(reply).map(locator -> new AmadeusPnr(locator,
                people(reply).stream().map(Person::traveler).toList(), segments(reply)));
    }

    /**
     * @param state the connector's state of the PNR it read
     */
    static Read imported(Element reply, String requestedPnr, Function<AmadeusPnr, String> state) {
        Optional<String> locator = AmadeusPnrReply.controlNumber(reply);
        if (locator.isEmpty()) {
            return new Read.Refused(null);
        }
        List<Segment> segments = segments(reply);
        if (segments.stream().anyMatch(s -> !s.status().isEmpty() && !CONFIRMED.contains(s.status()))) {
            return new Read.Refused(MSG_UNCONFIRMED);
        }
        List<Person> people = people(reply);
        List<String> mismatches = documents(reply, people);
        if (!mismatches.isEmpty()) {
            return new Read.Refused(MSG_MISMATCH + " " + String.join(" ", mismatches));
        }
        contacts(reply, people);
        AmadeusPnr pnr = new AmadeusPnr(locator.get(), people.stream().map(Person::traveler).toList(), segments);
        List<ImportedPnr.Journey> journeys = pnr.journeys().stream().map(j -> new ImportedPnr.Journey(
                j.getFirst().origin(), j.getLast().destination(), j.getFirst().departure().toLocalDate(),
                j.getFirst().cabinClass())).toList();
        String airlinePnr = children(reply, "originDestinationDetails").stream()
                .flatMap(d -> children(d, "itineraryInfo").stream())
                .flatMap(i -> first(i, "itineraryReservationInfo").stream())
                .flatMap(i -> AmadeusPnrReply.text(i, "controlNumber").stream()).findFirst().orElse(null);
        String office = first(reply, "securityInformation").flatMap(s -> AmadeusPnrReply.text(s, "officeId"))
                .orElse(null);
        return new Read.Pnr(pnr, new ImportedPnr(locator.get().isEmpty() ? requestedPnr : locator.get(), airlinePnr,
                office, null, null, ticketed(reply, segments), passengers(people), journeys, state.apply(pnr)));
    }

    // ---------------------------------------------------------------- flights

    private static List<Segment> segments(Element reply) {
        Map<String, String> groups = groups(reply);
        return AmadeusPnrReply.itinerary(reply).stream()
                .filter(i -> first(i, "elementManagementItinerary").flatMap(m -> AmadeusPnrReply.text(m, "segmentName"))
                        .filter("AIR"::equals).isPresent())
                .map(i -> segment(i, groups)).toList();
    }

    /** Legacy connects the flights of a CNX segment grouping. */
    private static Map<String, String> groups(Element reply) {
        Map<String, String> groups = new HashMap<>();
        for (Element grouping : children(reply, "segmentGroupingInfo")) {
            if (!AmadeusPnrReply.text(grouping, "groupingCode").filter("CNX"::equalsIgnoreCase).isPresent()) {
                continue;
            }
            List<String> tattoos = children(grouping, "marriageDetail").stream()
                    .flatMap(m -> AmadeusPnrReply.text(m, "tatooNum").stream()).toList();
            String group = String.join("-", tattoos);
            tattoos.forEach(t -> groups.put(t, group));
        }
        return groups;
    }

    private static Segment segment(Element info, Map<String, String> groups) {
        String tattoo = first(info, "elementManagementItinerary").flatMap(m -> first(m, "reference"))
                .flatMap(r -> AmadeusPnrReply.text(r, "number")).orElse("");
        Element product = first(info, "travelProduct").orElseThrow();
        Element times = first(product, "product").orElseThrow();
        String carrier = first(product, "companyDetail").flatMap(c -> AmadeusPnrReply.text(c, "identification"))
                .orElse("");
        Element details = first(product, "productDetails").orElseThrow();
        String operating = first(info, "legInfo").flatMap(l -> first(l, "operatingCompany"))
                .map(Element::getTextContent).map(String::trim).filter(o -> !o.isEmpty()).orElse(carrier);
        Optional<Element> flight = first(info, "flightDetail");
        LocalDateTime departure = dateTime(times, "depDate", "depTime");
        LocalDateTime arrival = dateTime(times, "arrDate", "arrTime");
        // "0315": the flight time; local times of two airports otherwise.
        int minutes = flight.flatMap(f -> AmadeusPnrReply.text(f, "duration")).filter(d -> d.matches("\\d{3,4}"))
                .map(d -> Integer.parseInt(d) / 100 * 60 + Integer.parseInt(d) % 100)
                .orElse((int) Math.max(0, Duration.between(departure, arrival).toMinutes()));
        return new Segment(tattoo, groups.getOrDefault(tattoo, ""), carrier,
                AmadeusPnrReply.text(details, "identification").orElse(""),
                first(product, "boardpointDetail").flatMap(b -> AmadeusPnrReply.text(b, "cityCode")).orElse(""),
                first(product, "offpointDetail").flatMap(b -> AmadeusPnrReply.text(b, "cityCode")).orElse(""),
                departure, arrival, AmadeusPnrReply.text(details, "classOfService").orElse(""),
                cabin(first(info, "cabinDetails").flatMap(c -> AmadeusPnrReply.text(c, "classDesignator")).orElse("")),
                first(info, "relatedProduct").flatMap(r -> AmadeusPnrReply.text(r, "status")).orElse(""), operating,
                flight.flatMap(f -> AmadeusPnrReply.text(f, "departTerminal")).orElse(null),
                flight.flatMap(f -> first(f, "arrivalStationInfo")).flatMap(a -> AmadeusPnrReply.text(a, "terminal"))
                        .orElse(null), minutes, flight.flatMap(f -> AmadeusPnrReply.text(f, "equipment")).orElse(null));
    }

    private static LocalDateTime dateTime(Element product, String date, String time) {
        LocalDate day = LocalDate.parse(AmadeusPnrReply.text(product, date).orElseThrow(), TRAVEL_DATE);
        return day.atTime(AmadeusPnrReply.text(product, time).map(t -> LocalTime.parse(t, DateTimeFormatter
                .ofPattern("HHmm"))).orElse(LocalTime.MIDNIGHT));
    }

    /** Legacy took every cabin but M, F and C for premium economy; Y is economy too. */
    static String cabin(String code) {
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "M", "Y" -> "ECONOMY";
            case "F" -> "FIRST CLASS";
            case "C" -> "BUSINESS";
            case "" -> "";
            default -> "PREMIUM ECONOMY";
        };
    }

    /** An FA (ticket) element for one of the flights, as legacy marks a journey ticketed. */
    private static boolean ticketed(Element reply, List<Segment> segments) {
        Set<String> flights = segments.stream().map(Segment::tattoo).collect(Collectors.toSet());
        return AmadeusPnrReply.dataElements(reply).stream().filter(e -> "FA".equals(AmadeusPnrReply.segmentName(e)))
                .flatMap(e -> references(e, "ST").stream()).anyMatch(flights::contains);
    }

    private static List<String> references(Element element, String qualifier) {
        return first(element, "referenceForDataElement").stream().flatMap(r -> children(r, "reference").stream())
                .filter(r -> AmadeusPnrReply.text(r, "qualifier").filter(qualifier::equalsIgnoreCase).isPresent())
                .flatMap(r -> AmadeusPnrReply.text(r, "number").stream()).toList();
    }

    // ---------------------------------------------------------------- passengers

    /** A passenger while the PNR is read. */
    private static final class Person {
        Traveler traveler;
        String title;
        LocalDate birthDate;
        Boolean female;
        String email;
        String phone;
        String passportNumber;
        LocalDate passportExpiry;
        String nationality;

        Person(String tattoo, String type, String firstName, String lastName, LocalDate birthDate) {
            Name name = name(firstName, lastName);
            this.traveler = new Traveler(tattoo, type, name.first(), name.last());
            this.title = name.title().isEmpty() && type.equals("INF") ? "Infant" : name.title();
            this.birthDate = birthDate;
        }

        Traveler traveler() {
            return traveler;
        }

        String type() {
            return traveler.type();
        }
    }

    /** Adults, then children, then infants, as legacy sorts them; an infant shares its adult's reference. */
    private static List<Person> people(Element reply) {
        List<Person> people = new ArrayList<>();
        for (Element info : children(reply, "travellerInfo")) {
            String tattoo = first(info, "elementManagementPassenger").flatMap(m -> first(m, "reference"))
                    .flatMap(r -> AmadeusPnrReply.text(r, "number")).orElse("");
            List<Element> data = children(info, "passengerData");
            if (data.isEmpty()) {
                continue;
            }
            Element traveller = first(data.getFirst(), "travellerInformation").orElseThrow();
            String surname = first(traveller, "traveller").flatMap(t -> AmadeusPnrReply.text(t, "surname")).orElse("");
            List<Element> named = children(traveller, "passenger");
            if (named.isEmpty()) {
                continue;
            }
            Optional<LocalDate> birth = birthDate(data.getFirst());
            // An infant written with its adult ("JOHN MR(INFBABY/01MAR25)") brings the date of birth.
            boolean infantWithAdult = named.size() > 1;
            Element adult = named.getFirst();
            people.add(new Person(tattoo, type(AmadeusPnrReply.text(adult, "type").orElse("")),
                    AmadeusPnrReply.text(adult, "firstName").orElse(""), surname,
                    infantWithAdult ? null : birth.orElse(null)));
            if (infantWithAdult) {
                people.add(new Person(tattoo, "INF", AmadeusPnrReply.text(named.get(1), "firstName").orElse(""),
                        surname, birth.orElse(null)));
            } else if (data.size() > 1) {
                Element infant = first(data.get(1), "travellerInformation").orElseThrow();
                people.add(new Person(tattoo, "INF", first(infant, "passenger")
                        .flatMap(p -> AmadeusPnrReply.text(p, "firstName")).orElse(""),
                        first(infant, "traveller").flatMap(t -> AmadeusPnrReply.text(t, "surname")).orElse(surname),
                        birthDate(data.get(1)).orElse(null)));
            }
        }
        people.sort(Comparator.comparingInt(p -> ORDER.indexOf(p.type())));
        return people;
    }

    private static String type(String code) {
        String type = code.trim().toUpperCase(Locale.ROOT);
        return type.startsWith("IN") ? "INF" : type.startsWith("C") ? "CHD" : "ADT";
    }

    private static Optional<LocalDate> birthDate(Element passengerData) {
        return first(passengerData, "dateOfBirth").flatMap(d -> first(d, "dateAndTimeDetails"))
                .flatMap(d -> AmadeusPnrReply.text(d, "date")).map(AmadeusPnrReader::date);
    }

    /** "15032021", "150321" or "15MAR21"; null when it is none of them. */
    static LocalDate date(String value) {
        try {
            String text = value.trim();
            if (text.matches("\\d{8}")) {
                return LocalDate.parse(text, DateTimeFormatter.ofPattern("ddMMuuuu"));
            }
            return text.matches("\\d{6}") ? LocalDate.parse(text, BIRTH_DATE) : LocalDate.parse(text, SHORT_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Fills the passengers from their SSR DOCS, as legacy {@code findAndValidatePassenger}: a document must name a
     * passenger of its reference, and a child's or infant's (an adult's when both have one) date of birth.
     *
     * @return one line per document that names nobody
     */
    private static List<String> documents(Element reply, List<Person> people) {
        List<String> mismatches = new ArrayList<>();
        for (Element element : AmadeusPnrReply.dataElements(reply)) {
            Optional<Element> ssr = "SSR".equals(AmadeusPnrReply.segmentName(element))
                    ? first(element, "ssr").filter(s -> AmadeusPnrReply.text(s, "type").filter("DOCS"::equals)
                    .isPresent()) : Optional.empty();
            String[] parts = ssr.flatMap(s -> AmadeusPnrReply.text(s, "freeText")).map(t -> t.split("/", -1))
                    .orElse(new String[0]);
            if (parts.length <= 8 || parts[5].isBlank()) {
                continue;
            }
            String last = parts[7].trim();
            String firstName = parts[8].trim();
            LocalDate birth = parts[4].isBlank() || parts[4].equals("0000000") ? null : date(parts[4]);
            Person matched = null;
            String reason = null;
            for (String tattoo : references(element, "PT")) {
                for (Person person : people.stream().filter(p -> p.traveler.tattoo().equals(tattoo)).toList()) {
                    boolean name = !person.traveler.lastName().isEmpty() && !last.isEmpty()
                            && firstNameMatches(firstName, person.traveler.firstName())
                            && last.equalsIgnoreCase(person.traveler.lastName());
                    boolean born = person.type().equals("ADT") && person.birthDate == null
                            || birth != null && birth.equals(person.birthDate);
                    if (name && born) {
                        matched = person;
                        break;
                    }
                    reason = !name && !born ? "Name and/or date of birth" : !name ? "Name" : "Date of birth";
                }
                if (matched != null) {
                    break;
                }
            }
            if (matched == null) {
                if (reason != null) {
                    mismatches.add(last + "/" + firstName + ": " + reason
                            + " mismatch between the SSR DOCS and the ticket.");
                }
                continue;
            }
            String gender = parts[5].trim().toUpperCase(Locale.ROOT);
            matched.female = gender.startsWith("F") ? Boolean.TRUE : gender.startsWith("M") ? Boolean.FALSE : null;
            matched.passportNumber = parts[2].isBlank() ? null : parts[2].trim();
            matched.nationality = parts[3].isBlank() ? null : parts[3].trim();
            if (birth != null) {
                matched.birthDate = birth;
            }
            matched.passportExpiry = parts[6].isBlank() || parts[6].equals("0000000") ? null : expiry(parts[6]);
        }
        return mismatches;
    }

    private static LocalDate expiry(String value) {
        try {
            return LocalDate.parse(value.trim(), EXPIRY_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean firstNameMatches(String document, String passenger) {
        return !document.isEmpty() && !passenger.isEmpty() && (document.equalsIgnoreCase(passenger)
                || name(document, "").first().equalsIgnoreCase(passenger));
    }

    /** AP elements of an adult or child: P02 is the e-mail, 7 the mobile number. */
    private static void contacts(Element reply, List<Person> people) {
        for (Element element : AmadeusPnrReply.dataElements(reply)) {
            if (!"AP".equals(AmadeusPnrReply.segmentName(element))) {
                continue;
            }
            Optional<Element> text = first(element, "otherDataFreetext");
            String kind = text.flatMap(t -> first(t, "freetextDetail")).flatMap(d -> AmadeusPnrReply.text(d, "type"))
                    .orElse("");
            Optional<String> value = text.flatMap(t -> AmadeusPnrReply.text(t, "longFreetext"));
            Optional<Person> person = references(element, "PT").stream().flatMap(tattoo -> people.stream()
                    .filter(p -> p.traveler.tattoo().equals(tattoo) && !p.type().equals("INF"))).findFirst();
            if (person.isEmpty() || value.isEmpty()) {
                continue;
            }
            if (kind.equalsIgnoreCase("P02")) {
                person.get().email = value.get().toLowerCase(Locale.ROOT);
            } else if (kind.equals("7")) {
                person.get().phone = value.get().replace("+", "");
            }
        }
    }

    private static List<ImportedPnr.Passenger> passengers(List<Person> people) {
        List<ImportedPnr.Passenger> passengers = new ArrayList<>();
        boolean leadFound = false;
        for (Person person : people) {
            boolean lead = !leadFound && person.type().equals("ADT");
            leadFound |= lead;
            Integer adult = null;
            if (person.type().equals("INF")) {
                for (int i = 0; i < people.size(); i++) {
                    if (people.get(i).type().equals("ADT")
                            && people.get(i).traveler.tattoo().equals(person.traveler.tattoo())) {
                        adult = i + 1;
                        break;
                    }
                }
            }
            int age = person.birthDate == null ? 0 : Math.max(0, Period.between(person.birthDate, LocalDate.now())
                    .getYears());
            passengers.add(new ImportedPnr.Passenger(switch (person.type()) {
                case "CHD" -> PaxType.CHD;
                case "INF" -> PaxType.INF;
                default -> PaxType.ADT;
            }, person.title, person.traveler.firstName(), person.traveler.lastName(), person.female,
                    person.birthDate, person.type().equals("INF") && person.birthDate != null ? Math.max(1, age) : age,
                    lead, adult, person.email, person.phone, person.passportNumber, person.passportExpiry,
                    person.nationality));
        }
        return passengers;
    }

    record Name(String title, String first, String last) {
    }

    /** Amadeus writes the title after the first name, with or without a space ("JOHN MR", "JOHNMR"). */
    static Name name(String firstName, String lastName) {
        String first = firstName.trim().toUpperCase(Locale.ROOT);
        String last = lastName.trim().toUpperCase(Locale.ROOT);
        int space = first.lastIndexOf(' ');
        if (space > 0) {
            return TITLES.contains(first.substring(space + 1))
                    ? new Name(first.substring(space + 1), first.substring(0, space).trim(), last)
                    : new Name("", first, last);
        }
        return TITLES.stream().filter(t -> !t.equals("DR") && first.endsWith(t) && first.length() > t.length())
                .findFirst().map(t -> new Name(t, first.substring(0, first.length() - t.length()), last))
                .orElse(new Name("", first, last));
    }
}
