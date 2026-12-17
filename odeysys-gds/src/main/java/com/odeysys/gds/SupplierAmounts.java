package com.odeysys.gds;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Supplier amounts in the agency's currency. */
public final class SupplierAmounts {

    private SupplierAmounts() {
    }

    /** Legacy {@code getConvertedValue}: {@code DecimalFormat("#.00")}. */
    public static BigDecimal convert(BigDecimal amount, BigDecimal rate) {
        return amount.multiply(rate).setScale(2, RoundingMode.HALF_EVEN);
    }
}
