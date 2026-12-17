package com.odeysys.common.importpnr.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** What the import of a PNR checks in this system, and the history row it leaves. */
@Repository
@RequiredArgsConstructor
public class ImportPnrRepository {

    /** Legacy {@code HoldPccFilterType.WHITELIST}. */
    private static final int WHITELIST = 1;

    private final JdbcClient jdbc;

    /** @param imported {@code IMPORT_PNR_CASE = 1}; @param agencyCode null when a branch booked it */
    public record BookedPnr(int bookingStatus, boolean imported, String agencyCode, String branchCode, int createdBy) {
    }

    /** Legacy {@code GET_PNR_ORIGIN_STATUS} and {@code SP_PNR_AGENCY_AND_BRANCH}: the bookings of a PNR, newest first. */
    public List<BookedPnr> bookings(String pnr) {
        return jdbc.sql("""
                        SELECT BOOKING_STATUS, IMPORT_PNR_CASE, AGENCY_ID, BRANCH_ID, CREATED_BY FROM TT_TS_FLIGHT_BOOK
                        WHERE FB_BOOKING_REF_NO IN (SELECT S.FB_BOOKING_REF_NO FROM TT_TS_FB_SEGMENT_DETAIL S
                                                    WHERE S.SP_PNR = ?)
                        ORDER BY ID DESC""")
                .param(pnr)
                .query((rs, i) -> new BookedPnr(rs.getInt(1), rs.getInt(2) == 1, agency(rs.getString(3)),
                        rs.getString(4), rs.getInt(5)))
                .list();
    }

    /** Legacy wrote the text "null" for a branch user's agency. */
    private static String agency(String code) {
        return code == null || code.isBlank() || "null".equalsIgnoreCase(code) ? null : code;
    }

    /** Legacy {@code HoldPccValidationService.validate}: the office is on the credential's whitelist. */
    public boolean isOfficeAllowed(int credentialId, String officeId) {
        return officeId != null && jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_HOLD_PCC_OFFICE_FILTER H JOIN TT_TS_OFFICE O ON O.ID = H.OFFICE_ID
                        WHERE H.SUPPLIER_CREDENTIAL_ID = ? AND UPPER(O.OFFICE_ID) = UPPER(?) AND H.FILTER_TYPE = ?""")
                .params(credentialId, officeId, WHITELIST).query(Integer.class).single() > 0;
    }

    /**
     * Legacy {@code isRestrictedAirline}: the airline's name when the branch keeps the agency from ticketing it.
     */
    public Optional<String> restrictedAirline(String branchCode, int agencyGroupId, String airlineCode) {
        return jdbc.sql("""
                        SELECT COALESCE(A.AIRLINE_NAME, A.AIRLINE_CODE) FROM TT_ORG_AGENCY O
                        JOIN TT_TS_AIRLINES A ON A.CONTENT_ID = O.AIRLINE_CODE
                        WHERE O.ORGANIZATION_ID = ? AND O.AGENCY_ID = ? AND A.AIRLINE_CODE = ?
                          AND A.STATUS = 1 AND A.APPROVAL_STATUS = 1 LIMIT 1""")
                .params(branchCode, agencyGroupId, airlineCode).query(String.class).optional();
    }

    /** Legacy {@code NATIONALITY_NAME_QUERY}. */
    public Optional<String> countryName(String countryCode) {
        return countryCode == null ? Optional.empty()
                : jdbc.sql("SELECT COUNTRY_NAME FROM TT_COUNTRY WHERE COUNTRY_CODE = ? LIMIT 1")
                .param(countryCode).query(String.class).optional();
    }

    /** Legacy {@code savePnr}: the import PNR report reads it. */
    public void saveHistory(String pnr, int agencyGroupId, int branchGroupId, int userId, int credentialId,
                            String officeId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_TS_PNR_IMPORT_HISTORY (SP_PNR, AGENCY_ID, BRANCH_ID, AGENT_ID, IMPORT_DATE_TIME,
                            PCC_ID, PNR_CREATED_BY_OFFICE_ID) VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(pnr, String.valueOf(agencyGroupId), String.valueOf(branchGroupId), userId, now, credentialId,
                        officeId).update();
    }
}
