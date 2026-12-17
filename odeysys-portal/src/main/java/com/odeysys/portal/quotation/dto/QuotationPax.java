package com.odeysys.portal.quotation.dto;

import java.util.List;

/**
 * Legacy {@code PaxDTO}: a saved traveller offered as quote client, and the body of {@code validate-passenger}.
 *
 * @param phone {@code <code>-<number>}
 */
public record QuotationPax(String firstName, String lastName, List<String> email, String phone, String nationality,
                           boolean newUser) {
}
