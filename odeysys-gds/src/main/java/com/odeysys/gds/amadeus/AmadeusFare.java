package com.odeysys.gds.amadeus;

import java.math.BigDecimal;

/**
 * What ticketing needs of the pricing.
 *
 * @param total for all travelers, in the account's currency
 */
record AmadeusFare(BigDecimal total, String platingCarrier) {
}
