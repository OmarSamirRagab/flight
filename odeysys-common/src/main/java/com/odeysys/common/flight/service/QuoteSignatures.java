package com.odeysys.common.flight.service;

import com.odeysys.common.flight.dto.ServiceQuote;

/** Which fields of each quoted option are signed: its price, its identity and its expiry. */
final class QuoteSignatures {

    private QuoteSignatures() {
    }

    static ServiceQuote.BundleMeta signed(QuoteSigner signer, String token, ServiceQuote.BundleMeta m) {
        return new ServiceQuote.BundleMeta(m.adultTotalPrice(), m.adultTotalTax(), m.adultFeePrice(),
                m.childTotalPrice(), m.childTotalTax(), m.childFeePrice(), m.infantTotalPrice(), m.infantTotalTax(),
                m.infantFeePrice(), m.bundleCode(), m.bundleName(), m.origin(), m.destination(), m.includedServices(),
                m.flightId(), m.expiresAt(), signer.sign(token, "bundle", fields(m)));
    }

    static boolean valid(QuoteSigner signer, String token, ServiceQuote.BundleMeta m) {
        return signer.valid(m.signature(), m.expiresAt(), token, "bundle", fields(m));
    }

    private static Object[] fields(ServiceQuote.BundleMeta m) {
        return new Object[]{m.adultTotalPrice(), m.adultTotalTax(), m.adultFeePrice(), m.childTotalPrice(),
                m.childTotalTax(), m.childFeePrice(), m.infantTotalPrice(), m.infantTotalTax(), m.infantFeePrice(),
                m.bundleCode(), m.bundleName(), m.flightId(), m.expiresAt()};
    }
}
