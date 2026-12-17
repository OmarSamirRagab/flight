package com.odeysys.common.reissue.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;

import java.time.LocalDate;
import java.util.List;

/**
 * Legacy {@code ReissueReviewResponseDto}: the booking as it stands ({@code currentOffer}, from the database) beside
 * the held offer ({@code newOffer}), and the passengers.
 */
public record ReissueReviewResponse(Graph currentOffer, Graph newOffer, List<Passenger> passengers) {

    /**
     * Legacy {@code PassengerResponseDTO}.
     *
     * @param passengerType 1 adult, 2 child, 3 infant
     */
    public record Passenger(Integer sequence, Integer passengerType, Integer title,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Integer assignedTo, Name name,
                            boolean leadPassenger,
                            @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd") LocalDate dob,
                            String email, Phone phone, Document document,
                            @JsonInclude(JsonInclude.Include.NON_EMPTY) String selectedPassengerId,
                            String nationality, String ticketNumber) {}

    public record Name(String firstName, String lastName) {}

    public record Phone(long number, String code) {}

    /** @param type {@code IDENTITY_TYPE}: 0 none, 1 passport, 2 iqama, 3 national id */
    public record Document(Integer type, String id,
                           @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
                           LocalDate expirationDate) {}
}
