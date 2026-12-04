package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Legacy request {@code Document}: {@code type} 1 passport, 2 iqama, 3 national id; date {@code yyyy-MM-dd}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PassengerDocument(Integer type, String id, String expirationDate) {
}
