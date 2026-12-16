package com.odeysys.portal.booking.dto;

import com.odeysys.common.flight.dto.ServiceQuote;

import java.util.List;

/** {@code POST /v2/booking/ssr-quote} (legacy {@code PassengerFlightServiceQuoteDto}); infants are left out. */
public record SsrQuoteResponse(List<Passenger> passengers, String offerId, String responseId) {

    /**
     * Legacy {@code Passenger} as it was mapped back: {@code assignedTo} and {@code frequentFlyer} are always null,
     * dates are epoch millis (midnight in the server zone).
     */
    public record Passenger(Integer sequence, Integer passengerType, Integer title, Integer assignedTo,
                            PassengerName name, boolean leadPassenger, Long dob, String email, Phone phone,
                            Document document, String nationality, String selectedPassengerId, String ticketNumber,
                            FrequentFlyer frequentFlyer, String passengerRefID, ServiceQuote flightServiceQuote) {
    }

    public record Phone(Long number, String code) {
    }

    public record Document(Integer type, String id, Long expirationDate) {
    }
}
