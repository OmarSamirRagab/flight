package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code GenericApiResponseDto<VoidTicketResponse>}: the tickets are voided; the payload is the credit. */
@JsonPropertyOrder({"statusCode", "message", "payload"})
public record VoidTicketResponse(int statusCode, String message, Payload payload) {

    /**
     * @param requestStatus 2 credited, 6 waits for an admin, 8 the credit failed and an admin finishes it
     * @param creditAmount  credited now or on approval, after {@code voidCharge}
     */
    @JsonPropertyOrder({"requestStatus", "voidCharge", "creditAmount"})
    public record Payload(int requestStatus, RefundMoney voidCharge, RefundMoney creditAmount) {}
}
