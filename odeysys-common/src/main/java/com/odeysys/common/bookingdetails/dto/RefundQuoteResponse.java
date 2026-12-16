package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code SearchBookingQuoteResponse}; {@code status} is text and also the HTTP status. */
@JsonPropertyOrder({"quote", "message", "status", "success"})
public record RefundQuoteResponse(Quote quote, String message, String status, boolean success) {

    /** Legacy {@code RefundQuoteDto}, in the booking currency. */
    @JsonPropertyOrder({"providerId", "actionType", "refundToken", "originalAmount", "moneyBackAmount",
            "cancellationPenalty", "discount", "cancellationCharge", "netRefundAmount", "passengerOriginalData",
            "expiresAt"})
    public record Quote(String providerId, String actionType, String refundToken, RefundMoney originalAmount,
                        RefundMoney moneyBackAmount, RefundMoney cancellationPenalty, RefundMoney discount,
                        RefundMoney cancellationCharge, RefundMoney netRefundAmount,
                        List<PassengerData> passengerOriginalData, String expiresAt) {}

    /** Legacy {@code PassengerRefundDataDto}. */
    @JsonPropertyOrder({"ticketNumber", "passengerOriginalAmount", "passengerRefundAmount", "passengerPenaltyAmount",
            "passengerNo", "passengerName", "passengerType"})
    public record PassengerData(String ticketNumber, RefundMoney passengerOriginalAmount,
                                RefundMoney passengerRefundAmount, RefundMoney passengerPenaltyAmount, int passengerNo,
                                String passengerName, int passengerType) {}
}
