package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Read-only SQL behind the action buttons of a booking: refund, void, auto reissue and release PNR. */
@Repository
@RequiredArgsConstructor
public class BookingActionsRepository {

    /** {@code TT_TS_VOID_PNR_CONFIG.ALL_AIRLINES} of a configuration for every airline. */
    private static final int ALL_AIRLINES = -11;

    private final JdbcClient jdbc;

    /** An active void configuration covering an agency and a credential. */
    public record VoidConfigRow(int id, Integer supplierType, boolean codeShareEligible, Integer voidHours,
            boolean allAirlines, boolean restrictedAirline) {}

    public record ConfigAirlineRow(int configId, String airlineCode) {}

    /** Legacy {@code IS_REISSUE_RELATED_BOOKING}: made by an auto reissue, or replaced by one. */
    public boolean isReissueRelated(String bookingRefNo) {
        return exists(jdbc.sql("""
                        SELECT 1 FROM TT_TS_FLIGHT_BOOK WHERE FB_BOOKING_REF_NO = :ref AND IS_AUTO_REISSUE = 1
                        UNION ALL
                        SELECT 1 FROM TT_TS_REISSUE_BOOKING_HISTORY WHERE OLD_BOOKING_REF = :ref AND REISSUE_TYPE = 1
                        LIMIT 1""")
                .param("ref", bookingRefNo));
    }

    /** The booking was replaced by an auto reissue. */
    public boolean isAutoReissued(String bookingRefNo) {
        return exists(jdbc.sql("SELECT 1 FROM TT_TS_REISSUE_BOOKING_HISTORY WHERE OLD_BOOKING_REF = :ref "
                + "AND REISSUE_TYPE = 1 LIMIT 1").param("ref", bookingRefNo));
    }

    public boolean isAgencyRefundAllowed(String agencyId) {
        return exists(jdbc.sql("SELECT 1 FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = :id AND REFUND_ALLOWED = 1 LIMIT 1")
                .param("id", agencyId));
    }

    /** Passengers with a recorded refund of any status, or in an online request that is not rejected or failed. */
    public Set<Integer> refundedOrInProgressPassengers(String bookingRefNo) {
        return new HashSet<>(jdbc.sql("""
                        SELECT CD.PASSENGER_NO FROM REFUND_DETAILS RD
                        JOIN CANCELLATION_DETAILS CD ON CD.SEQ_NO = RD.SEQ_NO
                        WHERE RD.BOOKING_REF_NO = :ref AND CD.PASSENGER_NO IS NOT NULL
                        UNION
                        SELECT P.PASSENGER_NO FROM AUTOMATIC_REFUND_REQUEST_PAX_DETAILS P
                        JOIN AUTOMATIC_REFUND_REQUESTS R ON R.AUTO_REFUND_ID = P.PARENT_AUTO_REFUND_ID
                        WHERE R.FB_BOOKING_REF_NO = :ref AND R.STATUS IN (1, 2, 6, 8)
                              AND P.PASSENGER_NO IS NOT NULL""")
                .param("ref", bookingRefNo)
                .query(Integer.class)
                .list());
    }

    /** Any online refund or void request, whatever its status. */
    public boolean hasRefundRequest(String bookingRefNo) {
        return exists(jdbc.sql("SELECT 1 FROM AUTOMATIC_REFUND_REQUESTS WHERE FB_BOOKING_REF_NO = :ref LIMIT 1")
                .param("ref", bookingRefNo));
    }

    /** The organization may auto reissue tickets of the credential, and the credential is still assigned to it. */
    public boolean isAutoReissueCredential(String organizationId, int credentialId) {
        return exists(jdbc.sql("""
                        SELECT 1 FROM TT_ORGANIZATION ORG
                        JOIN TT_ORG_AUTO_REISSUE_CREDENTIALS RC ON RC.ORGANIZATION_ID = ORG.ORGANIZATION_ID
                        JOIN TT_TS_SUPPLIER_CREDENTIAL CRED ON CRED.CREDENTIAL_ID = RC.CREDENTIAL_ID AND CRED.STATUS = 1
                        JOIN TT_TS_SUPPLIER SUP ON SUP.SUPPLIER_ID = CRED.SUPPLIER_ID AND SUP.STATUS = 1
                             AND SUP.APPROVAL_STATUS = 1
                        WHERE ORG.ORGANIZATION_ID = :org AND ORG.AUTO_REISSUE_ENABLED = 1 AND RC.CREDENTIAL_ID = :credential
                          AND (EXISTS (SELECT 1 FROM TT_ORG_PRODUCTS_SUPPLIER_MAP PS
                                       WHERE PS.ORGANIZATION_ID = RC.ORGANIZATION_ID
                                         AND PS.SUPPLIER_ID = CRED.SUPPLIER_ID AND PS.CREDENTIAL_ID = CRED.CREDENTIAL_ID)
                            OR EXISTS (SELECT 1 FROM TT_ORG_PCC_MAP PCC
                                       WHERE PCC.ORGANIZATION_ID = RC.ORGANIZATION_ID
                                         AND PCC.SUPPLIER_ID = CRED.SUPPLIER_ID
                                         AND PCC.CREDENTIAL_ID = CRED.CREDENTIAL_ID))
                        LIMIT 1""")
                .param("org", organizationId).param("credential", credentialId));
    }

    public boolean isPnrReleased(String bookingRefNo) {
        return exists(jdbc.sql("SELECT 1 FROM TT_TS_RELEASED_PNR_DETAILS WHERE FB_BOOKING_REF_NO = :ref LIMIT 1")
                .param("ref", bookingRefNo));
    }

    // ---------------------------------------------------------------- void

    /** Legacy {@code fetchGroupIdByOrg}: the agency's group, for an active and approved agency only. */
    public Optional<Integer> agencyGroupId(String agencyId) {
        return jdbc.sql("""
                        SELECT GM.GROUP_ID FROM TT_ORGANIZATION ORG JOIN TT_USER_GROUP GM ON ORG.GROUP_ID = GM.GROUP_ID
                        WHERE ORG.ORGANIZATION_ID = ? AND ORG.APPROVAL_STATUS = 1 AND ORG.STATUS = 1 LIMIT 1""")
                .param(agencyId)
                .query((rs, i) -> rs.getInt(1))
                .optional();
    }

    /** Legacy {@code findActiveConfigsForBooking}: configurations selecting the agency first, then the newest. */
    public List<VoidConfigRow> voidConfigs(int agencyGroupId, int credentialId) {
        return jdbc.sql("""
                        SELECT C.ID, C.SUPPLIER_TYPE, C.CODE_SHARE_ELIGIBLE, C.VOID_HOURS, C.ALL_AIRLINES,
                               C.IS_RESTRICTED_AIRLINE, COUNT(ALB.CONFIG_ID) > 0 AS ALL_AGENCIES
                        FROM TT_TS_VOID_PNR_CONFIG C
                        JOIN TT_TS_VOID_PNR_CONFIG_CREDENTIAL CC ON CC.CONFIG_ID = C.ID AND CC.CREDENTIAL_ID = :credential
                        LEFT JOIN TT_TS_VOID_PNR_CONFIG_BRANCH ALB ON ALB.CONFIG_ID = C.ID AND ALB.ALL_AGENCY = 1
                        LEFT JOIN TT_TS_VOID_PNR_CONFIG_AGENCY SAG ON SAG.CONFIG_ID = C.ID AND SAG.AGENCY_ID = :agency
                             AND SAG.IS_RESTRICTED = 0
                        LEFT JOIN TT_TS_VOID_PNR_CONFIG_AGENCY RAG ON RAG.CONFIG_ID = C.ID AND RAG.AGENCY_ID = :agency
                             AND RAG.IS_RESTRICTED = 1
                        LEFT JOIN TT_USER_GROUP AGG ON AGG.GROUP_ID = :agency
                        LEFT JOIN TT_TS_VOID_PNR_CONFIG_BRANCH AGB ON AGB.CONFIG_ID = C.ID AND AGB.ALL_AGENCY = 1
                             AND AGB.BRANCH_ID = AGG.PARENT_GROUP
                        WHERE C.STATUS = 1 AND (SAG.CONFIG_ID IS NOT NULL
                              OR (AGB.CONFIG_ID IS NOT NULL AND RAG.CONFIG_ID IS NULL))
                        GROUP BY C.ID ORDER BY ALL_AGENCIES, C.ID DESC""")
                .param("credential", credentialId).param("agency", agencyGroupId)
                .query((rs, i) -> new VoidConfigRow(rs.getInt(1), (Integer) rs.getObject(2, Integer.class),
                        rs.getBoolean(3), rs.getObject(4, Integer.class), rs.getInt(5) == ALL_AIRLINES,
                        rs.getInt(6) == 1))
                .list();
    }

    public List<ConfigAirlineRow> voidConfigAirlines(Collection<Integer> configIds) {
        return jdbc.sql("""
                        SELECT CA.CONFIG_ID, A.AIRLINE_CODE FROM TT_TS_VOID_PNR_CONFIG_AIRLINE CA
                        JOIN TT_TS_AIRLINES A ON A.CONTENT_ID = CA.AIRLINE_ID WHERE CA.CONFIG_ID IN (:ids)""")
                .param("ids", configIds)
                .query((rs, i) -> new ConfigAirlineRow(rs.getInt(1), rs.getString(2)))
                .list();
    }

    /** The airport's offset from GMT in hours; 0 when the column is null, empty for an unknown airport. */
    public Optional<Double> airportGmt(String airportCode) {
        return jdbc.sql("""
                        SELECT A.GMT FROM TT_AIRPORT_DETAILS A JOIN TT_COUNTRY B ON A.COUNTRY_ID = B.COUNTRY_ID
                        JOIN TT_CITY C ON A.CITY_ID = C.CITY_ID WHERE A.AIRPORT_CODE = ? LIMIT 1""")
                .param(airportCode)
                .query((rs, i) -> rs.getDouble(1))
                .optional();
    }

    /** ISO code of the credential's first country. */
    public Optional<String> credentialCountryCode(int credentialId) {
        return jdbc.sql("""
                        SELECT COALESCE(CO.COUNTRY_CODE, '') FROM TT_TS_SUPPLIER_CREDENTIAL_COUNTRY CC
                        JOIN TT_COUNTRY CO ON CO.COUNTRY_ID = CC.COUNTRY_ID
                        WHERE CC.CREDENTIAL_ID = ? ORDER BY CC.SEQUENCE LIMIT 1""")
                .param(credentialId)
                .query(String.class)
                .optional();
    }

    private static boolean exists(JdbcClient.StatementSpec statement) {
        return !statement.query((rs, i) -> 1).list().isEmpty();
    }
}
