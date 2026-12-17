package com.odeysys.admin.agency.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/** What approving or rejecting an agency reads and writes. */
@Repository
@RequiredArgsConstructor
public class AgencyApprovalRepository {

    private static final String DEFAULT_CLASSIFICATION = "C";

    private final JdbcClient jdbc;

    /** The login of the agency's owner contact. */
    public record Owner(int userId, String name, String email) {
    }

    public record Contact(String email, String phone) {
    }

    public void decide(String code, int approvalStatus, int status, String remarks, int decidedBy) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_ORGANIZATION SET APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?, APPROVAL_BY = ?,
                            APPROVAL_DATE = ?, LAST_MOD_TIME = ?, TRANSACTION_ID = ?, POS_OBJECT_ID = ORGANIZATION_ID
                        WHERE ORGANIZATION_ID = ?""")
                .param(approvalStatus).param(status).param(remarks).param(decidedBy).param(now).param(now)
                .param(System.currentTimeMillis()).param(code)
                .update();
    }

    /** The login name is {@code <agency code>:<e-mail of the contact>}; empty when the owner has none, whoever else does. */
    public Optional<Owner> findOwner(String code) {
        return jdbc.sql("""
                        SELECT u.USER_ID, u.FIRST_NAME, u.EMAIL FROM TT_ORG_CONTACTS c
                        JOIN TT_USER u ON u.USER_ALIAS = CONCAT(c.ORGANIZATION_ID, ':', c.EMAIL)
                        WHERE c.ORGANIZATION_ID = ? AND c.IS_AGENCY_OWNER = 1 ORDER BY c.SEQUENCE LIMIT 1""")
                .param(code)
                .query((rs, i) -> new Owner(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .optional();
    }

    /** {@code DISABLE_SIGNIN} and {@code USER_STATUS} are 1 for a user who can log in. */
    public void updateOwnerStatus(int userId, int status) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_USER SET USER_STATUS = ?, DISABLE_SIGNIN = ?, LAST_MOD_TIME = ?, LAST_MODIFIED_PASS_TIME = ?
                        WHERE USER_ID = ?""")
                .param(status).param(status).param(now).param(now).param(userId)
                .update();
    }

    /** Leaves an agency that already has a classification as it is. */
    public void assignDefaultClassification(int agencyId, int userId) {
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES (ATTRIBUTE_ASSIGNMENT_ID, AGENCY_ID, CATEGORY_ATTRIBUTE_ID, CREATED_BY)
                        SELECT a.ATTRIBUTE_ASSIGNMENT_ID, ?, a.CATEGORY_ATTRIBUTE_ID, ?
                        FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS a
                        JOIN TT_ORG_CATEGORY_ATTRIBUTES d ON d.CATEGORY_ATTRIBUTE_ID = a.CATEGORY_ATTRIBUTE_ID
                        WHERE d.ATTRIBUTE_NAME = ? AND NOT EXISTS (
                            SELECT 1 FROM TT_AGENCY_ASSIGNED_ATTRIBUTES x
                            JOIN TT_ORG_CATEGORY_ATTRIBUTES y ON y.CATEGORY_ATTRIBUTE_ID = x.CATEGORY_ATTRIBUTE_ID
                            WHERE x.AGENCY_ID = ? AND y.CATEGORY_ID = d.CATEGORY_ID)
                        ORDER BY a.ATTRIBUTE_ASSIGNMENT_ID LIMIT 1""")
                .param(agencyId).param(userId).param(DEFAULT_CLASSIFICATION).param(agencyId)
                .update();
    }

    /** First contact of the branch the agency belongs to. */
    public Optional<Contact> findBranchContact(int agencyId) {
        return jdbc.sql("""
                        SELECT c.EMAIL, c.PHONE FROM TT_USER_GROUP g
                        JOIN TT_ORGANIZATION b ON b.GROUP_ID = g.PARENT_GROUP
                        JOIN TT_ORG_CONTACTS c ON c.ORGANIZATION_ID = b.ORGANIZATION_ID
                        WHERE g.GROUP_ID = ? ORDER BY c.SEQUENCE LIMIT 1""")
                .param(agencyId)
                .query((rs, i) -> new Contact(rs.getString(1), rs.getString(2)))
                .optional();
    }
}
