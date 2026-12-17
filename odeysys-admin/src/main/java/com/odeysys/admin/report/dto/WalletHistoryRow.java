package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One line of an organization's wallet history (legacy {@code WalletHistoryDtoResponse}).
 *
 * @param id           running number over the whole history, from 1
 * @param creationTime epoch milliseconds, as legacy; null on the "Start Balance" and "End Balance" lines
 * @param type         "Start Balance", "F_Flight", "Online Refund", "Offline Refund", "Refund", "Topup", another type's
 *                     number, or "End Balance"
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "creationTime", "organizationId", "orderId", "transactionId", "type", "creditAmount",
        "debitAmount", "currency"})
public record WalletHistoryRow(int id, Long creationTime, String organizationId, String orderId, String transactionId,
                               String type, double creditAmount, double debitAmount, String currency) {
}
