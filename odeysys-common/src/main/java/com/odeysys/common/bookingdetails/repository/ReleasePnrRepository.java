package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Optional;

/** SQL of release PNR. */
@Repository
@RequiredArgsConstructor
public class ReleasePnrRepository {

    private final JdbcClient jdbc;

    /** {@code TT_TS_RELEASED_PNR_DETAILS}; the group ids may be null. */
    public record ReleasedPnr(String bookingRef, String orderId, String supplierPnr, String userName,
            String supplierName, Integer branchGroupId, Integer agencyGroupId, String serviceType) {}

    /** {@code ORDER_ID} of a flight booking ({@code TT_TS_FLIGHT_BOOK.ID}). */
    public Optional<String> orderId(int flightId) {
        return jdbc.sql("SELECT ORDER_ID FROM TT_TS_FLIGHT_BOOK WHERE ID = ? AND ORDER_ID IS NOT NULL")
                .param(flightId)
                .query(String.class)
                .optional();
    }

    /** Galileo's locator of the whole record, from the first journey. */
    public Optional<String> universalRecordLocator(int flightId) {
        return jdbc.sql("""
                        SELECT COALESCE(UNIVERSAL_RECORD_LOCATOR, '') FROM TT_TS_FB_SEGMENT_DETAIL WHERE ID = ?
                        ORDER BY SEGMENT_NO LIMIT 1""")
                .param(flightId)
                .query(String.class)
                .optional().filter(locator -> !locator.isBlank());
    }

    /** Legacy {@code saveReleasedPnrRecord}: the released record and the booking's flag, together. */
    @Transactional
    public void saveReleased(ReleasedPnr pnr, int userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_RELEASED_PNR_DETAILS (FB_BOOKING_REF_NO, ORDER_ID, SUPPLIER_PNR, USERNAME,
                            SUPPLIER_NAME, BRANCH_GROUP_ID, AGENCY_GROUP_ID, SERVICE_TYPE, RELEASED_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .param(pnr.bookingRef()).param(pnr.orderId()).param(pnr.supplierPnr()).param(pnr.userName())
                .param(pnr.supplierName()).param(pnr.branchGroupId()).param(pnr.agencyGroupId())
                .param(pnr.serviceType()).param(now).update();
        jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET IS_PNR_RELEASED = 1, LAST_UPDATED_BY = ?, LAST_MOD_TIME = NOW()
                        WHERE FB_BOOKING_REF_NO = ?""")
                .params(userId, pnr.bookingRef()).update();
    }
}
