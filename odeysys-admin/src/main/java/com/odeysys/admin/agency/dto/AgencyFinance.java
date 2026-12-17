package com.odeysys.admin.agency.dto;

import java.math.BigDecimal;
import java.util.List;

/** The payment part of the agency form. */
public final class AgencyFinance {

    private AgencyFinance() {
    }

    /**
     * @param paymentOptionIds         every payment option of the agency
     * @param bookingPaymentOptionIds  those that can pay a booking
     * @param topUpPaymentOptionIds    those that can top up the wallet
     * @param paymentOptionSurcharges  bank charge set on this agency; banks that inherit it are left out
     */
    public record PaymentSetting(Integer invoiceGeneration, BigDecimal creditLimit, BigDecimal topUpLimit,
                                 List<TargetDate> targetDates, Integer creditTerm, Double reachingPercentage,
                                 Integer warningPrompt, Integer outstandingThreshold, boolean creditAgency,
                                 List<Integer> paymentOptionIds, List<Integer> bookingPaymentOptionIds,
                                 List<Integer> topUpPaymentOptionIds, List<Surcharge> paymentOptionSurcharges) {
    }

    public record TargetDate(Long target, Integer month, Integer year) {
    }

    public record Surcharge(Integer paymentOptionId, Double surchargePercent) {
    }
}
