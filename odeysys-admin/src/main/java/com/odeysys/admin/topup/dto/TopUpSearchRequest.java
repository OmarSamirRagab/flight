package com.odeysys.admin.topup.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * @param startDate   MM/dd/yyyy, like {@code endDate}; without dates the last 14 days, with status 5 today
 * @param status      {@code TOP_UP_STATUS}; 5 means all, of one day only
 * @param paymentType code of a {@code TopUpPaymentType}
 * @param refNo       reference of the top-up
 * @param paymentMode C offline, A online
 */
public record TopUpSearchRequest(List<String> agencyCodes, String startDate, String endDate, @NotNull Integer status,
                                 Integer paymentType, String refNo, String receiptNo, String paymentMode) {
}
