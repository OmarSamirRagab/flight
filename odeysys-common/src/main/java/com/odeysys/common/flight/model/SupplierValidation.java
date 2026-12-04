package com.odeysys.common.flight.model;

import java.util.List;

/**
 * Passenger-form validation the frontend applies per passenger type (legacy {@code SupplierValidationDto}); same JSON
 * as legacy, nulls written.
 */
public record SupplierValidation(PaxValidation adult, PaxValidation child, PaxValidation infant) {

    /** Legacy {@code SupplierPaxValidator}: one rule list per form field, in legacy field order. */
    public record PaxValidation(
            List<Rule> passengerType,
            List<Rule> sequence,
            List<Rule> selectedPassengerId,
            List<Rule> leadPassenger,
            List<Rule> title,
            List<Rule> firstName,
            List<Rule> lastName,
            List<Rule> dob,
            List<Rule> gender,
            List<Rule> email,
            List<Rule> phone,
            List<Rule> documentType,
            List<Rule> document,
            List<Rule> docExpiry,
            List<Rule> nationality,
            List<Rule> assignedTo,
            List<Rule> frequentFlyer,
            List<Rule> flyerNumber,
            List<Rule> combinations) {
    }

    /** Legacy {@code SupplierValidationValue}: {@code validationData} is null, a number, a {@link Limit} or a {@link Concat}. */
    public record Rule(String validationName, Object validationData) {
    }

    /** Legacy {@code Limit} (days). */
    public record Limit(Double minimum, Double maximum) {
    }

    /** Legacy {@code ConcateFields}. */
    public record Concat(List<String> fieldsNames, List<Rule> validations) {
    }
}
