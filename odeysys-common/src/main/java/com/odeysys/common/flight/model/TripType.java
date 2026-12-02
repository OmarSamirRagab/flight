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

    /** Case-insensitive, like legacy {@code TripType.of}; {@code null} for an unknown label. */
    @JsonCreator
    public static TripType fromLabel(String value) {
        for (TripType type : values()) {
            if (type.label.equalsIgnoreCase(value)) {
                return type;
            }
        }
        return null;
    }
}
