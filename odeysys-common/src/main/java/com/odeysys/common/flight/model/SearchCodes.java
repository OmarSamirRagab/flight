package com.odeysys.common.flight.model;

import java.util.List;

/**
 * Codes sent with the search of one supplier account: legacy {@code SupplierConfigModal.dealCodes} (GDS deal codes,
 * {@code TT_TS_GDS_DEALCODE}) and {@code promoCodes} (admin LCC promo codes, {@code TT_TS_LCC_PROMO_CODE}). Built per
 * search: legacy kept deal codes on the shared supplier config across searches, which is not reproduced.
 *
 * @param dealCodes  in query order, duplicates kept
 * @param promoCodes distinct, in {@code PROMO_CODE_ID} order
 */
public record SearchCodes(List<String> dealCodes, List<String> promoCodes) {

    public static final SearchCodes NONE = new SearchCodes(List.of(), List.of());

    public SearchCodes {
        dealCodes = dealCodes == null ? List.of() : List.copyOf(dealCodes);
        promoCodes = promoCodes == null ? List.of() : List.copyOf(promoCodes);
    }
}
