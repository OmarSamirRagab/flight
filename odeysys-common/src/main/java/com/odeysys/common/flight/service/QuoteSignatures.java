package com.odeysys.common.flight.service;

import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;

/**
 * Which fields of each quoted option are signed: its price, its identity and its expiry. Only fields the frontend sends
 * back unchanged; the fare recheck gives a new amount, actual amount, expiry and signature of a bag or meal.
 */
final class QuoteSignatures {

    private QuoteSignatures() {
    }

    static BundleMeta signed(QuoteSigner signer, String scope, BundleMeta m) {
        return new BundleMeta(m.adultTotalPrice(), m.adultTotalTax(), m.adultFeePrice(),
                m.childTotalPrice(), m.childTotalTax(), m.childFeePrice(), m.infantTotalPrice(), m.infantTotalTax(),
                m.infantFeePrice(), m.bundleCode(), m.bundleName(), m.origin(), m.destination(), m.includedServices(),
                m.flightId(), m.expiresAt(), signer.sign(scope, "bundle", fields(m)));
    }

    static boolean valid(QuoteSigner signer, String scope, BundleMeta m) {
        return signer.valid(m.signature(), m.expiresAt(), scope, "bundle", fields(m));
    }

    static String sign(QuoteSigner signer, String scope, BaggageMeta m) {
        return signer.sign(scope, "baggage", fields(m));
    }

    static boolean valid(QuoteSigner signer, String scope, BaggageMeta m) {
        return signer.valid(m.signature(), m.expiresAt(), scope, "baggage", fields(m));
    }

    static String sign(QuoteSigner signer, String scope, MealMeta m) {
        return signer.sign(scope, "meal", fields(m));
    }

    static boolean valid(QuoteSigner signer, String scope, MealMeta m) {
        return signer.valid(m.signature(), m.expiresAt(), scope, "meal", fields(m));
    }

    /** @param eligible a seat the passenger may not take gets a signature that does not pass as a chosen seat's */
    static String signSeat(QuoteSigner signer, String scope, boolean eligible, String segmentId, String cellId,
                           String cellCode, double price, long expiresAt) {
        return signer.sign(scope, eligible ? "seat" : "seat-not-eligible", segmentId, cellId, cellCode, price, expiresAt);
    }

    static boolean valid(QuoteSigner signer, String scope, SelectedSeat s) {
        return signer.valid(s.signature(), s.expiresAt(), scope, "seat", s.segmentCode(), s.cellId(), s.cellCode(),
                s.price(), s.expiresAt());
    }

    private static Object[] fields(BundleMeta m) {
        return new Object[]{m.adultTotalPrice(), m.adultTotalTax(), m.adultFeePrice(), m.childTotalPrice(),
                m.childTotalTax(), m.childFeePrice(), m.infantTotalPrice(), m.infantTotalTax(), m.infantFeePrice(),
                m.bundleCode(), m.bundleName(), m.flightId(), m.expiresAt()};
    }

    private static Object[] fields(BaggageMeta m) {
        return new Object[]{m.actualAmount(), m.amount(), m.ssrCode(), m.flightId(),
                Boolean.TRUE.equals(m.isBaggagePerSegment()), m.expiresAt()};
    }

    private static Object[] fields(MealMeta m) {
        return new Object[]{m.actualMealCharge(), m.mealCharge(), m.mealCode(), m.flightId(), m.expiresAt()};
    }
}
