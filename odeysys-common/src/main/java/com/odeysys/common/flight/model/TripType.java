package com.odeysys.common.flight.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Trip type, written and read as the legacy labels ({@code OneWay}, {@code RoundTrip}, {@code MultiCity}) like legacy
 * {@code NDCAPI.mapping.enums.TripType}.
 */
public enum TripType {
    ONE_WAY("OneWay"),
    ROUND_TRIP("RoundTrip"),
    MULTI_CITY("MultiCity");

    private final String label;

    TripType(String label) {
        this.label = label;
    }

    @JsonValue
    public String label() {
        return label;
    }

    /**
     * The label, case-insensitive (legacy {@code TripType.of}), or the number the frontend sends: legacy Jackson read a
     * number as the index into {NONE, ONEWAY, ROUND_TRIP, MULTI_CITY}, so 1, 2, 3. {@code null} when unknown.
     */
    @JsonCreator
    public static TripType fromLabel(String value) {
        if (value != null) {
            switch (value.trim()) {
                case "1": return ONE_WAY;
                case "2": return ROUND_TRIP;
                case "3": return MULTI_CITY;
                default: break;
            }
        }
        for (TripType type : values()) {
            if (type.label.equalsIgnoreCase(value)) {
                return type;
            }
        }
        return null;
    }
}
