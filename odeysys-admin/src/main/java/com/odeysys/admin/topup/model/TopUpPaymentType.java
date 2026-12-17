package com.odeysys.admin.topup.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** How an offline top-up was paid (legacy {@code PaymentType}); sent as <code>{"code": 0, "type": "bankTransfer"}</code>. */
@Getter
@RequiredArgsConstructor
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum TopUpPaymentType {
    BANK_TRANSFER(0, "bankTransfer"),
    BANK_DEPOSIT(1, "bankDeposit"),
    CASH_DEPOSIT(2, "cashDeposit"),
    DISCOUNT(3, "Discount"),
    REFUND(4, "Refund"),
    COMPENSATION(5, "Compensation"),
    Q_R_CODE_DEPOSIT(6, "qRCodeDeposit"),
    /** Written by the system only. */
    ON_FLY_MARKUP_REFUND(7, "OnFlyMarkupRefund");

    private final int code;
    private final String type;

    public static Optional<TopUpPaymentType> of(int code) {
        return Arrays.stream(values()).filter(type -> type.code == code).findFirst();
    }

    /** The ones an admin chooses from. */
    public static List<TopUpPaymentType> choices() {
        return Arrays.stream(values()).filter(type -> type != ON_FLY_MARKUP_REFUND).toList();
    }

    /** The portal stored some as {@code BANK_TRANSFER}, the rest as {@code bankTransfer}. */
    @JsonIgnore
    public List<String> getStoredValues() {
        return List.of(type, name());
    }
}
