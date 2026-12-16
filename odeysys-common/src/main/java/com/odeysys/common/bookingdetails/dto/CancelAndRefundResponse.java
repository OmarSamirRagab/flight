package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code CancelAndRefundResponse}.
 *
 * @param amountProcessed  credited now or on approval
 * @param autoRefundStatus 2 credited, 6 waits for an admin, 8 the credit failed and an admin finishes it
 */
@JsonPropertyOrder({"amountProcessed", "autoRefundStatus", "message", "status", "success"})
public record CancelAndRefundResponse(RefundMoney amountProcessed, Integer autoRefundStatus, String message,
                                      int status, boolean success) {}
