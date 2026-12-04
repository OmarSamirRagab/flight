package com.odeysys.common.flight.model;

/**
 * What the passenger page of a confirmed flight may offer (the flags of legacy {@code PaxDetailsImpl.prePaxDetails} and
 * {@code passengerDetail}); prices and the flight itself are added by the app that shows the page.
 *
 * @param defaultPhoneCode the part before the last {@code -} of the default phone, "" when there is none
 */
public record PassengerDetails(
        boolean iqamaAllowed,
        boolean documentAllowed,
        boolean paxEmailEntryAllowed,
        boolean ssrAllowed,
        boolean ssrRequired,
        boolean bundleAllowed,
        boolean bundleRequired,
        boolean bookAndHoldAllowed,
        boolean directBookAllowed,
        boolean seatAllowed,
        boolean seatRequired,
        boolean ndcIntegration,
        boolean addPaxAllowed,
        String defaultEmail,
        String defaultPhone,
        String defaultPhoneCode,
        SupplierValidation supplierValidation) {
}
