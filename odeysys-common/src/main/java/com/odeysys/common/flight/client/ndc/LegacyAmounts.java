package com.odeysys.common.flight.client.ndc;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Legacy {@code EsbUtil.getConvertedValue}: two decimals, {@code DecimalFormat("#0.00")} (half even on the double). */
public final class LegacyAmounts {

    private LegacyAmounts() {
    }

    /** With a dot whatever the server locale. */
    public static String text(double value) {
        return new DecimalFormat("#0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
    }

    public static double round(double value) {
        return Double.parseDouble(text(value));
    }
}
