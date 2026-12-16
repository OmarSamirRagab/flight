package com.odeysys.common.flight.model;

/**
 * The agent placing a booking: the legacy {@code UserSessionBean} fields the booking writes, plus what the app that
 * serves the booking configures ({@code booking.ref.pref} and the instance name).
 *
 * @param agentId          the agency organization id, null for a branch user (legacy session {@code agentId})
 * @param agencyGroupId    {@code TT_ORGANIZATION.GROUP_ID} of the agency (supplier accounts)
 * @param branchGroupId    {@code GROUP_ID} of the branch
 * @param bookingRefPrefix legacy message {@code booking.ref.pref} (booking references are prefix + {@code -BR-F...})
 * @param instanceId       written to {@code TT_TS_FLIGHT_BOOK.INSTANCE_ID} (legacy WildFly node name)
 */
public record BookingAgent(int userId, String agencyCode, String agencyName, String branchCode, String branchName,
                           String agentId, String branchId, String countryId, String email, int agencyGroupId,
                           int branchGroupId, String correlationId, String bookingRefPrefix, String instanceId) {
}
