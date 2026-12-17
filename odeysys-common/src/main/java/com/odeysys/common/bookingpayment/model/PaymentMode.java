package com.odeysys.common.bookingpayment.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * The payment modes a flight booking can be paid with (legacy {@code PaymentModeEnum}). Cash, credit card and mobile
 * payment are not offered for bookings: legacy let a request with mode 1 (cash) issue a ticket without any debit.
 */
public enum PaymentMode {

    WALLET(2, 0, null),
    BANQUE_MISR(14, 14, "BANQUE MISR"),
    CREDIT_AGRICOLE(16, 16, "CREDIT AGRICOLE");

    private final int id;
    private final int gatewayId;
    private final String gatewayName;

    PaymentMode(int id, int gatewayId, String gatewayName) {
        this.id = id;
        this.gatewayId = gatewayId;
        this.gatewayName = gatewayName;
    }

    /** Legacy {@code modeOfPayment}, {@code TT_TS_TRANSACTION.PAYMENT_MODE}. */
    public int id() {
        return id;
    }

    /** {@code TT_TS_TRANSACTION.PAYMENT_GATEWAY_ID}. */
    public int gatewayId() {
        return gatewayId;
    }

    /** Legacy {@code pgName}, the name the frontend sends back on the bank confirmation. */
    public String gatewayName() {
        return gatewayName;
    }

    public boolean isBank() {
        return gatewayId != 0;
    }

    public static Optional<PaymentMode> of(int id) {
        return Arrays.stream(values()).filter(mode -> mode.id == id).findFirst();
    }

    public static Optional<PaymentMode> ofGatewayName(String name) {
        return Arrays.stream(values()).filter(mode -> mode.gatewayName != null && name != null
                && mode.gatewayName.equalsIgnoreCase(name.trim())).findFirst();
    }
}
