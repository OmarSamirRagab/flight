package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;

import java.time.LocalDate;
import java.time.Period;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Passenger checks of the hold booking: port of legacy {@code FlightRestDaoImpl.validatePassengerDetails} (with
 * {@code SupplierValidatorFactory}, {@code DocumentHelper}, {@code NationalityPassportRule}) and of the per-supplier
 * {@code SupplierValidationFactory.validate} checks that legacy actually ran (Amadeus and AirSial).
 *
 * <p>Fails closed: legacy caught every exception of the validation and then booked anyway (a missing title, a null
 * name or a null document number made it return no error at all); here a missing value is an error of its own.
 * Errors are reported in the legacy text ({@code ErrorResponse.buildValidationErrors}) in a 400 {@code ErrorModel},
 * in passenger order (legacy used a {@code HashMap}, so its order was arbitrary). Keys and messages are legacy's.
 */
public final class PassengerValidator {

    static final String FIRST_NAME = "fname_";
    static final String LAST_NAME = "lname_";
    static final String FULL_NAME = "fullName_";
    static final String TITLE = "Title_";
    static final String AGE = "age_";
    static final String ASSIGNED_TO = "assignedTo_";
    static final String IQAMA = "IQAMA_";
    static final String NATIONAL_ID = "NATIONAL-ID_";
    static final String PASSPORT = "passport_";

    static final String NAME_CANNOT_BE_NULL = "name cannot be null";
    static final String TRAILING_SPACES = "Name can't have trailing spaces";
    static final String INVALID_CHARACTERS = "Invalid characters or too long";
    static final String SINGLE_SPACES = "Only single spaces allowed";
    static final String NAME_TOO_SHORT = "Name too short";
    static final String NAME_TOO_LONG = "Name too long";
    static final String WRONG_TITLE = "Inappropriate title for the specified gender";
    static final String EMPTY_DOB = "Empty Date Input Please Fill it";
    static final String INFANT_NOT_ASSIGNED = "Infant must be assigned to an existing adult from the passengers";
    static final String IQAMA_ERROR = "Invalid format, as IQAMA must be alphanumeric with a length of 13 and start with '2'";
    static final String NATIONAL_ID_ERROR =
            "Invalid format, as NATIONAL ID must be alphanumeric with a length of 13 and start with '1'";
    static final String PASSPORT_EXPIRED = "You need to renew your passport as it is expired";
    static final String PASSPORT_INVALID = "Please enter a valid value using letters and numbers only.";
    static final String PASSPORT_REQUIRED = "Please enter the passport number.";
    static final String PASSPORT_EXPIRY_REQUIRED = "Please enter a valid passport expiry date.";
    static final String EG_PASSPORT_ERROR =
            "Egyptian passport number must consist of 1 letter followed by 8 digits (e.g. A12345678)";
    static final String AMADEUS_INFANT_NAME =
            "combination length of( assigned adult first name,lastname,title) and infant (first name , last name) must not exceed 30 characters";
    static final String AMADEUS_ADULT_COMBINED =
            "combination length of first name,lastname and title must not exceed 46 characters";
    static final String AMADEUS_INFANT_COMBINED =
            "combination length of( assigned adult first name,lastname,title) and infant (first name , last name , title) must not exceed 26 characters";
    static final String AIR_SIAL_DOCUMENT = "Document";
    static final String AIR_SIAL_ID = "Document id";
    static final String AIR_SIAL_EXPIRY = "Document expiry date";

    private static final Pattern NAME = Pattern.compile("^([^\\p{N}\\p{S}\\p{C}\\p{P}]{2,50})$");
    private static final Pattern IQAMA_FORMAT = Pattern.compile("^2[a-zA-Z0-9]{9,12}$");
    private static final Pattern NATIONAL_ID_FORMAT = Pattern.compile("^1[a-zA-Z0-9]{9,12}$");
    private static final Pattern PASSPORT_FORMAT = Pattern.compile("^[a-zA-Z0-9]+$");
    private static final Pattern EG_PASSPORT_FORMAT = Pattern.compile("^[A-Za-z]\\d{8}$");
    private static final String AIR_ARABIA_EGYPT = "AirArabiaEgypt";
    private static final String FLYNAS = "FlyNas";
    /** Legacy {@code SupplierValidatorFactory}: AirSial validates documents, not names. */
    private static final Set<String> AIR_SIAL = Set.of("AirSialNDC", "AirSialKSA");
    private static final Set<String> AMADEUS = Set.of("Amadeus", "AmadeusNDC", "AmadeusKSANDC", "AmadeusUAENDC");
    /** Legacy {@code NationalityPassportRule.AIR_CAIRO}: the connector names of {@code Supplier.AirCairo}. */
    private static final Set<String> AIR_CAIRO = Set.of("airsmcairo", "airsmcairousa", "airsmcairouae",
            "airsmcairoksa", "aircairokwi");
    private static final int ADULT = 1;
    private static final int CHILD = 2;
    private static final int INFANT = 3;

    private PassengerValidator() {
    }

    /** One passenger as legacy validated it (titles and types turned into legacy names). */
    private record Pax(int index, PassengerInput input, String title, String gender, String type) {
        String first() {
            return input.firstName();
        }

        String last() {
            return input.lastName();
        }

        /** Legacy {@code PassengerMapper.toList}: "first last-email" (a missing e-mail is "" here, see README). */
        String key() {
            return input.firstName() + " " + input.lastName() + "-" + (input.email() == null ? "" : input.email());
        }
    }

    /**
     * @param international the trip asks for travel documents (legacy option {@code domestic} flag was false; see README)
     * @param countries     country of each airport of the trip
     * @throws LegacyErrorModelException 400 with every error found
     */
    public static void validate(ConfirmedFlight flight, List<PassengerInput> passengers, boolean international,
                                Map<String, AirportCountry> countries, LocalDate today) {
        Map<String, String> errors = errors(flight, passengers, international, countries, today);
        if (!errors.isEmpty()) {
            throw new LegacyErrorModelException(400, message(errors));
        }
    }

    /** Legacy {@code ErrorResponse.buildValidationErrors}: "- key : value , " per error, trimmed. */
    static String message(Map<String, String> errors) {
        StringBuilder message = new StringBuilder();
        errors.forEach((key, value) -> message.append("- ").append(key).append(" : ").append(value).append(" , "));
        return message.toString().trim();
    }

    static Map<String, String> errors(ConfirmedFlight flight, List<PassengerInput> inputs, boolean international,
                                      Map<String, AirportCountry> countries, LocalDate today) {
        Map<String, String> errors = new LinkedHashMap<>();
        String vendor = flight.offer().supplierName();
        List<Pax> passengers = new java.util.ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            PassengerInput p = inputs.get(i);
            String[] title = title(p.title());
            passengers.add(new Pax(i, p, title[0], title[1], type(p.passengerType())));
        }
        LocalDate ageDate = ageReferenceDate(flight.query());
        LocalDate departure = flight.offer().journeys().getFirst().segments().getFirst().departure().toLocalDate();
        boolean legsDomestic = firstJourneyDomestic(flight, countries);

        Map<String, Boolean> adultKeys = new HashMap<>();
        passengers.stream().filter(p -> "ADT".equals(p.type())).forEach(p -> adultKeys.put(p.key(), false));

        for (Pax p : passengers) {
            int i = p.index();
            String fullName = p.title() + " " + p.first() + " " + p.last();
            validateName(errors, vendor, FIRST_NAME + i, p.first(), fullName);
            validateName(errors, vendor, LAST_NAME + i, p.last(), fullName);
            if (!genderMatchesTitle(p.title(), p.gender())) {
                errors.put(TITLE + i, WRONG_TITLE);
            }
            validateAge(errors, AGE + i, p, ageDate, vendor);
            if ("INF".equals(p.type()) && !assign(p.input().assignedTo() == null ? null
                    : keyOf(passengers, p.input().assignedTo()), adultKeys)) {
                errors.put(ASSIGNED_TO + i, INFANT_NOT_ASSIGNED);
            }
            if (AMADEUS.contains(vendor) && "INF".equals(p.type())) {
                amadeusInfantName(errors, i, p, passengers);
            }
            validateDocument(errors, i, p, vendor, international, legsDomestic, today);
            if (international) {
                validateExpiry(errors, i, p.input().document(), departure);
            }
        }
        if (AMADEUS.contains(vendor)) {
            amadeusCombined(errors, passengers);
        }
        if (AIR_SIAL.contains(vendor)) {
            boolean allDomestic = allLegsDomestic(flight, countries);
            passengers.forEach(p -> airSialDocument(errors, p.input().document(), allDomestic, today));
        }
        return errors;
    }

    /** Legacy {@code TypeTitle}: code to title name and gender name. */
    private static String[] title(Integer code) {
        if (code == null) {
            return new String[]{"None", "None"};
        }
        return switch (code) {
            case 0 -> new String[]{"Mr", "Male"};
            case 1 -> new String[]{"Ms", "Female"};
            case 2 -> new String[]{"Mrs", "Female"};
            case 3 -> new String[]{"Miss", "Female"};
            case 4 -> new String[]{"Mstr", "Male"};
            case 5 -> new String[]{"Infant", "None"};
            default -> new String[]{"None", "None"};
        };
    }

    private static String type(Integer code) {
        if (code == null) {
            return "NONE";
        }
        return switch (code) {
            case ADULT -> "ADT";
            case CHILD -> "CHD";
            case INFANT -> "INF";
            default -> "NONE";
        };
    }

    /** Legacy {@code commonNameValidation} plus the supplier's length rule; a later rule overwrites an earlier one. */
    private static void validateName(Map<String, String> errors, String vendor, String key, String name,
                                     String fullName) {
        if (AIR_SIAL.contains(vendor)) {
            return;
        }
        if (name == null) {
            errors.put(key, NAME_CANNOT_BE_NULL);
            return;
        }
        if (!name.trim().equals(name)) {
            errors.put(key, TRAILING_SPACES);
        }
        if (!NAME.matcher(fullName).matches() && !NAME.matcher(name).matches()) {
            errors.put(key, INVALID_CHARACTERS);
        }
        if (name.contains("  ")) {
            errors.put(key, SINGLE_SPACES);
        }
        if (FLYNAS.equals(vendor)) {
            if (name.length() < 3) {
                errors.put(key, NAME_TOO_SHORT);
            }
            if (name.length() > 31) {
                errors.put(key, NAME_TOO_LONG);
            }
        } else if (name.length() < 2) {
            errors.put(key, NAME_TOO_SHORT);
        }
    }

    /** Legacy {@code validateGender}: only Mr for a male, Ms or Mrs for a female. */
    private static boolean genderMatchesTitle(String title, String gender) {
        return switch (gender) {
            case "Male" -> "Mr".equalsIgnoreCase(title);
            case "Female" -> "Ms".equalsIgnoreCase(title) || "Mrs".equalsIgnoreCase(title);
            default -> false;
        };
    }

    /**
     * Legacy age is in whole years ({@code Period}) at the "return date": one way the departure date, round trip the
     * return date, multi-city the last leg's date.
     */
    static LocalDate ageReferenceDate(FlightSearchQuery query) {
        if (query.tripType() == TripType.ONE_WAY) {
            return query.legs().getFirst().date();
        }
        return query.legs().getLast().date();
    }

    private static void validateAge(Map<String, String> errors, String key, Pax p, LocalDate ageDate,
                                    String vendor) {
        if (p.input().dob() == null) {
            errors.put(key, EMPTY_DOB);
            return;
        }
        int years = Period.between(p.input().dob(), ageDate).getYears();
        String error = switch (p.type()) {
            case "ADT" -> AIR_ARABIA_EGYPT.equals(vendor)
                    ? (years < 14 ? "Adult shouldn't be less than 14 years old based on " + AIR_ARABIA_EGYPT + " rules" : "")
                    : (years < 12 ? "Adult shouldn't be less than 12 years old based on " + vendor + " rules" : "");
            case "CHD" -> AIR_ARABIA_EGYPT.equals(vendor)
                    ? (years >= 14 || years < 2 ? "Child shouldn't be greater than 14 or less than 2 based on "
                    + AIR_ARABIA_EGYPT + " rules" : "")
                    : (years >= 12 || years < 2 ? "Child shouldn't be greater than 12 or less than 2 based on "
                    + vendor + " rules" : "");
            case "INF" -> years >= 2 ? "infant shouldn't be greater than 2 years old based on " + vendor + " rules" : "";
            default -> "";
        };
        if (!error.isEmpty()) {
            errors.put(key, error);
        }
    }

    /** The adult key of the infant's {@code assignedTo} sequence, null when no passenger has it. */
    private static String keyOf(List<Pax> passengers, int sequence) {
        return passengers.stream().filter(p -> Objects.equals(p.input().sequence(), sequence)).findFirst()
                .map(Pax::key).orElse(null);
    }

    /** Legacy {@code validateInfantAssignedToAdult}: an existing adult not yet holding another infant. */
    private static boolean assign(String adultKey, Map<String, Boolean> adultKeys) {
        if (adultKey == null || adultKey.isEmpty() || !adultKeys.containsKey(adultKey) || adultKeys.get(adultKey)) {
            return false;
        }
        adultKeys.put(adultKey, true);
        return true;
    }

    /** Legacy Amadeus infant check of {@code validatePassengerDetails}: the adult found by "first last" name. */
    private static void amadeusInfantName(Map<String, String> errors, int i, Pax infant, List<Pax> passengers) {
        Pax adult = adultOf(infant, passengers);
        if (adult != null && (str(adult.first()) + str(adult.last()) + adult.title() + str(infant.first())
                + str(infant.last()) + dob(adult) + dob(infant)).length() > 50) {
            errors.put(FULL_NAME + i, AMADEUS_INFANT_NAME);
        }
    }

    /**
     * Legacy {@code SupplierValidationFactory.defineAmadeusValidationList}, keyed from 1 as legacy counted. Legacy's
     * infant loop never ended ({@code i < size} instead of {@code j < size}) and its exception was swallowed, so the
     * infant rule and every passenger after the first infant were never checked; they are checked here.
     */
    private static void amadeusCombined(Map<String, String> errors, List<Pax> passengers) {
        for (Pax p : passengers) {
            int legacyIndex = p.index() + 1;
            if ("ADT".equals(p.type()) && (str(p.first()) + str(p.last()) + dob(p)).length() > 54) {
                errors.put(FULL_NAME + legacyIndex, AMADEUS_ADULT_COMBINED);
            }
            if ("INF".equals(p.type())) {
                Pax adult = adultOf(p, passengers);
                if (adult != null && (str(adult.first()) + str(adult.last()) + adult.title() + str(p.first())
                        + str(p.last()) + dob(p) + dob(p) + p.title()).length() > 54) {
                    errors.put(FULL_NAME + legacyIndex, AMADEUS_INFANT_COMBINED);
                }
            }
        }
    }

    private static Pax adultOf(Pax infant, List<Pax> passengers) {
        if (infant.input().assignedTo() == null) {
            return null;
        }
        return passengers.stream().filter(p -> Objects.equals(p.input().sequence(), infant.input().assignedTo()))
                .findFirst().orElse(null);
    }

    /**
     * IQAMA, national id and passport rules. A passenger without a document passes here (legacy failed on the null
     * document and returned no error at all); the expiry check below still catches it on an international trip.
     */
    private static void validateDocument(Map<String, String> errors, int i, Pax p, String vendor,
                                         boolean international, boolean legsDomestic, LocalDate today) {
        PassengerInput.Document document = p.input().document();
        if (document == null || document.type() == null) {
            return;
        }
        String id = document.id();
        switch (document.type()) {
            case 2 -> {
                if (AIR_SIAL.contains(vendor)) {
                    airSialDocument(errors, document, false, today);
                }
                if (id == null || !IQAMA_FORMAT.matcher(id).matches()) {
                    errors.put(IQAMA + i, IQAMA_ERROR);
                }
            }
            case 3 -> {
                if (AIR_SIAL.contains(vendor)) {
                    airSialDocument(errors, document, false, today);
                }
                if (id == null || !NATIONAL_ID_FORMAT.matcher(id).matches()) {
                    errors.put(NATIONAL_ID + i, NATIONAL_ID_ERROR);
                }
            }
            case 1 -> {
                boolean egyptianRule = AIR_CAIRO.contains(vendor == null ? "" : vendor.toLowerCase())
                        && "EG".equalsIgnoreCase(p.input().nationality());
                boolean valid = id != null && (egyptianRule ? EG_PASSPORT_FORMAT : PASSPORT_FORMAT).matcher(id).matches();
                if (AIR_SIAL.contains(vendor)) {
                    airSialDocument(errors, document, legsDomestic, today);
                }
                if (!valid && international) {
                    errors.put(PASSPORT + i, id == null || id.trim().isEmpty() ? PASSPORT_REQUIRED
                            : egyptianRule ? EG_PASSPORT_ERROR : PASSPORT_INVALID);
                }
            }
            default -> {
            }
        }
    }

    /** Legacy {@code validatePassportExpiryDate}: departure on or before the expiry; appended to a passport error. */
    private static void validateExpiry(Map<String, String> errors, int i, PassengerInput.Document document,
                                       LocalDate departure) {
        LocalDate expiry = document == null ? null : document.expirationDate();
        if (expiry != null && !departure.isAfter(expiry)) {
            return;
        }
        errors.merge(PASSPORT + i, expiry == null ? PASSPORT_EXPIRY_REQUIRED : PASSPORT_EXPIRED,
                (existing, added) -> existing + " " + added);
    }

    /** Legacy {@code AirSialValidator.validateDocument} (its keys carry no passenger index, as legacy). */
    private static void airSialDocument(Map<String, String> errors, PassengerInput.Document document,
                                        boolean domestic, LocalDate today) {
        if (document == null) {
            errors.put(AIR_SIAL_DOCUMENT, "invalid document");
            return;
        }
        if (document.expirationDate() == null || document.expirationDate().isBefore(today.plusMonths(6))) {
            errors.put(AIR_SIAL_EXPIRY, "expiry date should be at least 6 months from now");
        }
        String id = document.id();
        if (domestic && (id == null || !id.matches("^\\d{13}$"))) {
            errors.put(AIR_SIAL_ID, "invalid document id format, expected 13 digits");
        }
        if (!domestic && (id == null || !id.matches("^[a-zA-Z0-9]{9,15}$"))) {
            errors.put(AIR_SIAL_ID, "invalid document id format, expected 9-15 alphanumeric characters");
        }
    }

    /**
     * Legacy {@code FlightRestDaoImpl.isDomestic}: every leg of the first journey inside one country. Legacy read the
     * legs of the round-trip wrapper, which has none, so a round trip is never domestic here either.
     */
    private static boolean firstJourneyDomestic(ConfirmedFlight flight, Map<String, AirportCountry> countries) {
        if (flight.tripType() == TripType.ROUND_TRIP) {
            return false;
        }
        return flight.offer().journeys().getFirst().segments().stream().allMatch(s -> sameCountry(s, countries));
    }

    /** Legacy {@code SupplierValidationFactory.isDomestic}: every leg of every journey inside one country. */
    private static boolean allLegsDomestic(ConfirmedFlight flight, Map<String, AirportCountry> countries) {
        return flight.offer().journeys().stream().flatMap(j -> j.segments().stream())
                .allMatch(s -> sameCountry(s, countries));
    }

    private static boolean sameCountry(FlightOffer.Segment segment, Map<String, AirportCountry> countries) {
        AirportCountry origin = countries.get(segment.origin());
        AirportCountry destination = countries.get(segment.destination());
        return origin != null && origin.countryCode() != null && destination != null
                && origin.countryCode().equalsIgnoreCase(destination.countryCode());
    }

    private static String str(String value) {
        return value == null ? "" : value;
    }

    private static String dob(Pax p) {
        return p.input().dob() == null ? "" : p.input().dob().toString();
    }
}
