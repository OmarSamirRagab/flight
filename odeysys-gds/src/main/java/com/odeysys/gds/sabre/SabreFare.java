package com.odeysys.gds.sabre;

import java.math.BigDecimal;

/**
 * What ticketing needs of the pricing.
 *
 * @param total         for all travelers, in the account's currency
 * @param corporateCode the account code the fare needs, or null
 */
record SabreFare(BigDecimal total, String corporateCode, String platingCarrier) {
}
