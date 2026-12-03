package com.odeysys.portal.booking.dto;

/** Legacy {@code SearchBookingRequest}; dates are {@code yyyy-MM-dd}. {@code agencyId} is ignored (session). */
public record SearchRequest(String agencyId, String orderId, String bookingRef, String airlinePNR, String gdsPnr,
                            String paxFirstName, String paxLastName, String startDate, String endDate,
                            String invoiceNo, String clientName, String clientEmail, Integer bookingStatus,
                            String ticketNo, Integer agencyBookingStatus, String customerProfileId,
                            String travelDate, String searchAction) {
}
