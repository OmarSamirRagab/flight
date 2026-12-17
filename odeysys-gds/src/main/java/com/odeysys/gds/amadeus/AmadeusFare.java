package com.odeysys.gds.amadeus;

import java.math.BigDecimal;
import java.util.Map;

/**
 * What ticketing needs of the pricing.
 *
 * @param total      for all travelers, in the account's currency
 * @param fareBases  the fare basis of each flight, by its segment reference
 * @param negotiated priced as a negotiated fare
 */
record AmadeusFare(BigDecimal total, String platingCarrier, Map<String, String> fareBases, boolean negotiated) {

    AmadeusFare {
        fareBases = Map.copyOf(fareBases);
    }
}
