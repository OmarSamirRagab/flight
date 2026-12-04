package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.SupplierValidation;
import com.odeysys.common.flight.model.SupplierValidation.Concat;
import com.odeysys.common.flight.model.SupplierValidation.Limit;
import com.odeysys.common.flight.model.SupplierValidation.PaxValidation;
import com.odeysys.common.flight.model.SupplierValidation.Rule;

import java.util.List;
import java.util.Map;

/**
 * Passenger-form validation per supplier name: port of legacy {@code SupplierValidationFactory} (the configuration
 * sent to the frontend; legacy server-side checks of the booking step are not part of the passenger page).
 */
public final class SupplierValidations {

    private static final Rule DEFAULT = new Rule("default", null);
    private static final List<Rule> DEFAULT_LIST = List.of(DEFAULT);
    /** {@code 731d}: the ceil of 365.25 * 2, two years in days. */
    private static final double CHILD_MINIMUM = 731d;
    /** {@code 5114d}: fourteen years in days. */
    private static final double ADULT_MINIMUM = 5114d;

    static final SupplierValidation DEFAULT_VALIDATION = new SupplierValidation(defaults(), defaults(), defaults());

    private static final Map<String, SupplierValidation> BY_SUPPLIER = bySupplier();

    private SupplierValidations() {
    }

    /** Legacy {@code getSupplierValidation}: the supplier's configuration, else the default one. */
    public static SupplierValidation of(String supplierName) {
        return supplierName == null ? DEFAULT_VALIDATION : BY_SUPPLIER.getOrDefault(supplierName, DEFAULT_VALIDATION);
    }

    private static Map<String, SupplierValidation> bySupplier() {
        // defineAirArabiaValidationList
        SupplierValidation airArabia = new SupplierValidation(
                withDob(defaults(), new Rule("ageLimit", new Limit(ADULT_MINIMUM, null))),
                withDob(defaults(), new Rule("ageLimit", new Limit(CHILD_MINIMUM, ADULT_MINIMUM - 1))),
                defaults());
        // defineJazeeraValidationList: infants between 14 days and 2 years
        SupplierValidation jazeera = new SupplierValidation(defaults(), defaults(),
                withDob(defaults(), new Rule("ageLimit", new Limit(14d, CHILD_MINIMUM - 1))));
        // defineAmadeusValidationList: the combinations are replaced
        SupplierValidation amadeus = new SupplierValidation(
                withCombinations(defaults(), fullName(List.of("firstName", "lastName", "dob", "title"), 34)),
                defaults(),
                withCombinations(defaults(), fullName(List.of("firstName", "lastName", "dob", "title",
                        "ADT.firstName", "ADT.lastName", "ADT.title"), 54)));
        // defineAirSialValidationList: the default configuration (its check is server side)
        SupplierValidation airSial = new SupplierValidation(defaults(), defaults(), defaults());
        return Map.ofEntries(
                Map.entry("AirArabiaEgypt", airArabia),
                Map.entry("JazeeraAirwaysKWI", jazeera), Map.entry("ElJazeeraV4", jazeera),
                Map.entry("JazeeraAirways", jazeera), Map.entry("JazeeraAirwaysEG", jazeera),
                Map.entry("JazeeraV4EGY", jazeera),
                Map.entry("Amadeus", amadeus), Map.entry("AmadeusNDC", amadeus),
                Map.entry("AmadeusKSANDC", amadeus), Map.entry("AmadeusUAENDC", amadeus),
                Map.entry("AirSialNDC", airSial), Map.entry("AirSialKSA", airSial));
    }

    /** Legacy {@code SupplierPaxValidator.setAllToDefault}. */
    private static PaxValidation defaults() {
        List<Rule> d = DEFAULT_LIST;
        return new PaxValidation(d, d, d, d, d, d, d, d, d, d, d, d, d, d, d, d, d, d,
                fullName(List.of("firstName", "lastName"), 50));
    }

    private static List<Rule> fullName(List<String> fields, int maxLength) {
        return List.of(new Rule("fullNameValidation", new Concat(fields, List.of(new Rule("maxLength", maxLength)))));
    }

    private static PaxValidation withDob(PaxValidation v, Rule extra) {
        return new PaxValidation(v.passengerType(), v.sequence(), v.selectedPassengerId(), v.leadPassenger(), v.title(),
                v.firstName(), v.lastName(), List.of(DEFAULT, extra), v.gender(), v.email(), v.phone(),
                v.documentType(), v.document(), v.docExpiry(), v.nationality(), v.assignedTo(), v.frequentFlyer(),
                v.flyerNumber(), v.combinations());
    }

    private static PaxValidation withCombinations(PaxValidation v, List<Rule> combinations) {
        return new PaxValidation(v.passengerType(), v.sequence(), v.selectedPassengerId(), v.leadPassenger(), v.title(),
                v.firstName(), v.lastName(), v.dob(), v.gender(), v.email(), v.phone(), v.documentType(), v.document(),
                v.docExpiry(), v.nationality(), v.assignedTo(), v.frequentFlyer(), v.flyerNumber(), combinations);
    }
}
