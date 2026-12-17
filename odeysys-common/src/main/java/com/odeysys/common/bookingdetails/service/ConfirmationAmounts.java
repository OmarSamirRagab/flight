package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.InvoiceInfo;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.BookRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.InvoiceAmounts;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;

/** The price box of the e-ticket and confirmation pages: legacy {@code InvoiceCalculations}. */
final class ConfirmationAmounts {

    private static final int CHARGE_DECIMALS = 3;
    private static final int MULTI_CITY = 3;
    /** Their multi-city invoice holds the taxes of one journey only; the booking holds the total. */
    private static final Set<String> AIR_ARABIA =
            Set.of("AirArbia", "AirArabiaEgypt", "FlyJinnah", "3O", "AirArbiaUAE");

    private ConfirmationAmounts() {
    }

    /**
     * @param decimals         at least 2
     * @param currencyDecimals the currency's own, for the invoice amount
     */
    static InvoiceInfo invoice(FlightBookRow book, BookRow more, InvoiceAmounts i, double surcharge, int decimals,
                               int currencyDecimals, int roundUpStatus) {
        BigDecimal rate = BigDecimal.valueOf(more.exchangeRate());
        boolean bookingTaxes = AIR_ARABIA.contains(String.valueOf(book.supplierName()))
                && book.tripType() == MULTI_CITY;
        double taxes = charge(BigDecimal.valueOf(bookingTaxes ? more.totalFeeNTaxes() : i.feeNTaxes())
                .multiply(rate).doubleValue());
        double baseFare = BigDecimal.valueOf(i.baseFare()).multiply(rate)
                .add(BigDecimal.valueOf(i.odeysysMarkup()))
                .add(BigDecimal.valueOf(i.branchMarkDownFlag() == 0 ? charge(i.branchMarkup()) : 0))
                .add(BigDecimal.valueOf(i.agencyMarkup()))
                .add(BigDecimal.valueOf(i.agentMarkup())).doubleValue();
        return new InvoiceInfo(i.currency(), round(charge(i.serviceCharge()), decimals),
                round(charge(i.discount()), decimals), round(i.agencyInvoiceAmount(), currencyDecimals),
                round(i.feeNTaxes(), decimals), round(taxes, decimals), round(baseFare, decimals),
                BigDecimal.valueOf(total(i.agencyInvoiceAmount(), surcharge, roundUpStatus)));
    }

    /** The invoice rounded up (to a whole unit with round-up status 0, else to 3 decimals), plus the bank charge. */
    static double total(double invoice, double surcharge, int roundUpStatus) {
        BigDecimal total = roundUpStatus == 0 ? BigDecimal.valueOf(Math.ceil(invoice))
                : BigDecimal.valueOf(invoice).setScale(CHARGE_DECIMALS, RoundingMode.CEILING);
        return total.add(BigDecimal.valueOf(surcharge)).doubleValue();
    }

    private static double charge(double amount) {
        return BigDecimal.valueOf(amount).setScale(CHARGE_DECIMALS, RoundingMode.HALF_UP).doubleValue();
    }

    private static BigDecimal round(double amount, int decimals) {
        return BigDecimal.valueOf(amount).setScale(decimals, RoundingMode.HALF_UP);
    }
}
