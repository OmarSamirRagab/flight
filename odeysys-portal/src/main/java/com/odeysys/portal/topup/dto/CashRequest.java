package com.odeysys.portal.topup.dto;

public record CashRequest(Double amount, Double surChargeAmount, String receiptNo, Integer paymentType,
                          String remarks, String fileId) {
}
