package com.odeysys.common.bookingdetails.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.math.BigDecimal;

/** Legacy {@code AmountResDto}. */
@JsonPropertyOrder({"amount", "currency"})
public record RefundMoney(double amount, String currency) {

    public static RefundMoney of(BigDecimal amount, String currency) {
        return new RefundMoney(amount.doubleValue(), currency);
    }
}
