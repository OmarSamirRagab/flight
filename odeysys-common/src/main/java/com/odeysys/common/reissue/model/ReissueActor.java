package com.odeysys.common.reissue.model;

/**
 * The agent asking for a reissue step (legacy {@code ReissueActor}, portal side).
 *
 * @param userId        owns the reissue lock, as legacy: the session user id as text
 * @param agencyCode    the session agency code, compared with {@code TT_TS_FLIGHT_BOOK.AGENCY_ID}
 * @param agencyId      the session agency id (legacy {@code getAgencyId}), a fact of the reissue service charge rules
 * @param currency      the agency currency
 * @param roundUpStatus legacy {@code roundUpStatus}; @param decimals legacy {@code actualDecimalCount}
 * @param bookingFrom   legacy {@code bookingFrom}: 1 portal, 2 admin
 */
public record ReissueActor(String userId, String agencyCode, String agencyId, String branchId, String countryId,
                           String currency, int roundUpStatus, int decimals, int bookingFrom, String correlationId) {

    public boolean adminContext() {
        return bookingFrom == 2;
    }
}
