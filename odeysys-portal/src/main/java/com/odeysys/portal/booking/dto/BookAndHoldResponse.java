package com.odeysys.portal.booking.dto;

/** Legacy {@code BookAndHoldResponse}: the order and booking reference of the held booking. */
public record BookAndHoldResponse(String orderId, String bookingRef) {
}
