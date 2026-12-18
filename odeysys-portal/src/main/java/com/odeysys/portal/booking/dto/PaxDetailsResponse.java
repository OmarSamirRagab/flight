package com.odeysys.portal.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.flight.model.SupplierValidation;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;

/**
 * {@code GET /v2/booking/pax-details} (legacy {@code PaxDetailsResponseDto}, {@code @JsonInclude(NON_EMPTY)}: false and
 * 0 are written, null and "" are not). The order is the one legacy Jackson 2 wrote (checked with jackson-databind
 * 2.15.2 on the legacy class shape): field order, except {@code uccfTxn} and {@code ndcIntegration}, which come from
 * the getters of the fields {@code isUccfTxn} / {@code isNdcIntegration} and therefore go last.
 *
 * @param flightToken never filled by legacy either (always omitted)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PaxDetailsResponse(
        OffersResponse flight,
        double surchargepayment,
        double uccfTxnCharge,
        Money totalAmountAfterOnFlyMarkup,
        boolean bookingSaveFlag,
        boolean iqamaAllowed,
        boolean manualBooking,
        boolean changeEnable,
        boolean paxEmailEntryAllowed,
        boolean documentAllowed,
        boolean ssrAllowed,
        boolean ssrRequired,
        boolean bundleAllowed,
        boolean bundleRequired,
        boolean bookAndHoldAllowed,
        boolean directBookAllowed,
        boolean seatAllowed,
        boolean seatRequired,
        boolean addPaxAllowed,
        String defaultEmail,
        String defaultPhone,
        String defaultPhoneCode,
        String flightToken,
        SupplierValidation supplierValidation,
        boolean uccfTxn,
        boolean ndcIntegration) {
}
