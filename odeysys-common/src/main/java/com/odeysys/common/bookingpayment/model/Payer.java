package com.odeysys.common.bookingpayment.model;

/**
 * Who pays: the session fields the payment rules read (legacy {@code UserSessionBean}).
 *
 * @param organization  whose wallet pays: the agency code, the branch code for a branch user
 * @param userType      3 = agent with an optional share of the agency wallet
 * @param bookingFrom   1 = portal
 * @param roundUpStatus 0 = amounts are rounded up to a whole number
 * @param decimals      {@code TT_CURRENCY.DECIMAL_COUNT} of the agency currency
 * @param refPrefix     legacy message {@code booking.ref.pref}
 * @param sessionId     kept in {@code TT_TS_TRANSACTION.JSESSION_ID}
 * @param instanceId    written to {@code TT_TS_FLIGHT_BOOK.INSTANCE_ID}
 */
public record Payer(int userId, int userType, String organization, String currency, int bookingFrom,
                    int roundUpStatus, int decimals, String refPrefix, String sessionId, String instanceId) {
}
