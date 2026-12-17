package com.odeysys.common.reissue.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a confirmed reissue writes about the booking it replaced: legacy {@code saveReissueHistory},
 * {@code markBookingReissued} and {@code updateReissueHistoryRecordData}, SQL unchanged.
 */
@Repository
@RequiredArgsConstructor
public class ReissueBookRepository {

    /** {@code TT_ENUM_VALUES.REISSUE_TYPE} of an automated reissue. */
    public static final int AUTO = 1;

    private final JdbcClient jdbc;

    public void insertHistory(String oldBookingRef, String newBookingRef) {
        jdbc.sql("INSERT INTO TT_TS_REISSUE_BOOKING_HISTORY(OLD_BOOKING_REF, NEW_BOOKING_REF, REISSUE_TYPE) VALUES (?,?,?)")
                .params(oldBookingRef, newBookingRef, AUTO).update();
    }

    /**
     * Retires the reissued booking: status 7 on the booking, its journeys, tickets and extras, 29 on its order line and
     * order, and a queue history row. Only from status 2, so it runs once. @return the booking rows changed
     */
    @Transactional
    public int markReissued(String bookingRef, int userId) {
        int updated = jdbc.sql("UPDATE TT_TS_FLIGHT_BOOK SET BOOKING_STATUS = 7, LAST_MOD_TIME = NOW() "
                + "WHERE FB_BOOKING_REF_NO = ? AND BOOKING_STATUS = 2").param(bookingRef).update();
        if (updated == 0) {
            return 0;
        }
        jdbc.sql("UPDATE TT_TS_FB_SEGMENT_DETAIL SET BOOKING_STATUS = 7 WHERE FB_BOOKING_REF_NO = ? AND BOOKING_STATUS = 2")
                .param(bookingRef).update();
        jdbc.sql("UPDATE TT_TS_FB_PAX_SEG_BOOK_DETAIL SET TICKET_BOOKING_STATUS = 7 "
                + "WHERE FB_BOOKING_REF_NO = ? AND TICKET_BOOKING_STATUS = 2").param(bookingRef).update();
        jdbc.sql("UPDATE TT_TS_FB_PASSENGER_SSR SET BOOKING_STATUS = 7 WHERE FB_BOOKING_REF_NO = ? AND BOOKING_STATUS = 2")
                .param(bookingRef).update();
        if (jdbc.sql("UPDATE TT_TS_AGENT_ORDER_PRODUCT_REF SET AGENT_BOOKING_STATUS = 29, LAST_MOD_TIME = NOW(), "
                + "LAST_UPDATED_BY = ? WHERE BOOKING_REF_NO = ? AND AGENT_BOOKING_STATUS = 2")
                .params(userId, bookingRef).update() > 0) {
            jdbc.sql("UPDATE TT_TS_AGENT_ORDER AO SET AO.AGENT_BOOKING_STATUS = 29, AO.LAST_MOD_TIME = NOW(), "
                    + "AO.LAST_UPDATED_BY = ? WHERE AO.AGENT_BOOKING_STATUS = 2 AND AO.ID = (SELECT P.ID FROM "
                    + "TT_TS_AGENT_ORDER_PRODUCT_REF P WHERE P.BOOKING_REF_NO = ? LIMIT 1)")
                    .params(userId, bookingRef).update();
            jdbc.sql("INSERT INTO TT_TS_BOOKING_QUEUE_HISTORY (ID, QUEUE_SEQ, BOOKING_REF_NO, AGENT_BOOKING_STATUS, "
                    + "CREATION_TIME, CREATED_BY) SELECT P.ID, (SELECT COALESCE(MAX(H.QUEUE_SEQ), 0) + 1 FROM "
                    + "TT_TS_BOOKING_QUEUE_HISTORY H WHERE H.BOOKING_REF_NO = P.BOOKING_REF_NO), P.BOOKING_REF_NO, 29, "
                    + "NOW(), ? FROM TT_TS_AGENT_ORDER_PRODUCT_REF P WHERE P.BOOKING_REF_NO = ?")
                    .params(userId, bookingRef).update();
        }
        return updated;
    }

    /** @return the history rows changed */
    public int updateRecordData(String oldBookingRef, String newBookingRef, String recordData, boolean negative) {
        return jdbc.sql("UPDATE TT_TS_REISSUE_BOOKING_HISTORY SET RECORD_DATA = ?, IS_NEGATIVE_REISSUE = ? "
                        + "WHERE OLD_BOOKING_REF = ? AND NEW_BOOKING_REF = ?")
                .params(recordData, negative ? 1 : 0, oldBookingRef, newBookingRef).update();
    }
}
