package com.odeysys.common.transferpnr.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * SQL of transfer PNR (legacy {@code TransferPnrDaoImpl} and the organization queries it uses). A PNR is matched on
 * {@code SP_PNR} or {@code AIRLINE_PNR} of a segment, the latest booking first, as legacy.
 */
@Repository
@RequiredArgsConstructor
public class TransferPnrRepository {

    public static final int PENDING = 0;
    public static final int ACCEPTED = 1;
    public static final int REJECTED = 2;
    public static final int CANCELLED = 3;

    private final JdbcClient jdbc;

    /** Legacy {@code PnrDetails}: the latest booking with this PNR. */
    public record PnrBooking(String bookingRef, String branchId, String agencyId, Integer bookingStatus) {
    }

    /** Legacy {@code CHECK_PNR_EXISTS}. */
    public boolean pnrExists(String pnr) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_FB_SEGMENT_DETAIL WHERE SP_PNR = ? OR AIRLINE_PNR = ?")
                .params(pnr, pnr).query(Long.class).single() > 0;
    }

    /** Legacy {@code GET_PNR_DETAILS}. */
    public Optional<PnrBooking> findBooking(String pnr) {
        return jdbc.sql("""
                        SELECT b.FB_BOOKING_REF_NO, b.BRANCH_ID, b.AGENCY_ID, b.BOOKING_STATUS
                        FROM TT_TS_FLIGHT_BOOK b
                        JOIN TT_TS_FB_SEGMENT_DETAIL s ON b.FB_BOOKING_REF_NO = s.FB_BOOKING_REF_NO
                        WHERE s.SP_PNR = ? OR s.AIRLINE_PNR = ?
                        ORDER BY s.BOOKING_DATE DESC
                        LIMIT 1""")
                .params(pnr, pnr)
                .query((rs, i) -> new PnrBooking(rs.getString(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4)))
                .optional();
    }

    /** Legacy {@code CHECK_AGENCY_CODE_EXIST}. */
    public boolean agencyExists(String agencyCode) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                .param(agencyCode).query(Long.class).single() > 0;
    }

    /** The agency a pending request of this PNR is sent to, if any. */
    public Optional<String> findPendingTarget(String pnr) {
        return jdbc.sql("""
                        SELECT TO_AGENCY FROM TT_TS_TRANSFER_PNR_REQUEST
                        WHERE PNR = ? AND TRANSFER_PNR_REQUEST_STATUS = 0
                        ORDER BY ID DESC LIMIT 1""")
                .param(pnr).query(String.class).optional();
    }
}
