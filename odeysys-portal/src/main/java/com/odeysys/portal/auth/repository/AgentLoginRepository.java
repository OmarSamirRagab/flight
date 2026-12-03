package com.odeysys.portal.auth.repository;

import com.odeysys.portal.auth.model.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * The login's reads and writes outside {@code TT_USER}, as plain SQL with the same tables, joins and filters as the
 * legacy HQL/SQL ({@code QueryConstantRest}). Plain SQL keeps these read models free of entity mappings that
 * {@code ddl-auto=validate} would have to check against tables this app does not own.
 */
@Repository
@RequiredArgsConstructor
public class AgentLoginRepository {

    /** Organization type of an agency (legacy {@code getCompanyDetailsById(userId, 3)}). */
    private static final int ORGANIZATION_TYPE_AGENCY = 3;

    private final JdbcClient jdbc;

    public record OrganizationStatus(String organizationId, Integer status, Integer approvalStatus) {
    }

    /** Legacy {@code getAgentMapping}: the first organization of the user's groups (no ORDER BY, as legacy). */
    public Optional<OrganizationStatus> findOrganizationOfUser(int userId) {
        return jdbc.sql("""
                        SELECT om.ORGANIZATION_ID, om.STATUS, om.APPROVAL_STATUS
                        FROM TT_ORGANIZATION om
                        WHERE om.GROUP_ID IN (SELECT gu.GROUP_ID FROM TT_GROUP_USER_MAPPING gu WHERE gu.USER_ID = ?)
                        LIMIT 1""")
                .param(userId)
                .query((rs, i) -> new OrganizationStatus(rs.getString(1),
                        (Integer) rs.getObject(2, Integer.class), (Integer) rs.getObject(3, Integer.class)))
                .optional();
    }

    /** Company details row of legacy {@code FETCH_GROUP_BY_USER_ID} (agency, branch, parent company, currency). */
    public record CompanyDetails(String agentId, String agencyName, String branchId, String branchName,
                                 String agencyCode, String branchCode, String brandId, String countryId,
                                 String countryCode, String currencyCode, int decimalCount, int roundUpStatus,
                                 String mappedUserId, boolean importPnr, boolean transferPnr,
                                 boolean nativeCommandConsole) {
    }

    public Optional<CompanyDetails> findCompanyDetails(int userId) {
        return jdbc.sql("""
                        SELECT gm.GROUP_ID, gm.GROUP_NAME, gm1.GROUP_ID, gm1.GROUP_NAME,
                               om.ORGANIZATION_ID, om1.ORGANIZATION_ID, om1.BRAND,
                               om2.COUNTRY_ID, tc.COUNTRY_CODE, crr.CURRENCY_CODE,
                               crr.DECIMAL_COUNT, crr.ROUNDUP_STATUS, om.MAPPED_USER_ID,
                               om.IMPORT_PNR, om.TRANSFER_PNR, om.NATIVE_COMMAND_CONSOLE_IS_ENABLED
                        FROM TT_USER_GROUP gm, TT_USER_GROUP gm1, TT_ORGANIZATION om, TT_GROUP_USER_MAPPING gu,
                             TT_USER u, TT_ORGANIZATION om1, TT_USER_GROUP gm2, TT_ORGANIZATION om2,
                             TT_CURRENCY crr, TT_COUNTRY tc, TT_ORG_CONTACTS orgC
                        WHERE om.GROUP_ID = gm.GROUP_ID AND gu.GROUP_ID = gm.GROUP_ID AND u.USER_ID = gu.USER_ID
                          AND gm.PARENT_GROUP = gm1.GROUP_ID AND gm1.GROUP_ID = om1.GROUP_ID
                          AND gm2.GROUP_ID = om2.GROUP_ID AND om2.GROUP_ID = gm1.PARENT_GROUP
                          AND om2.CURRENCY_ID = crr.CURRENCY_ID AND tc.COUNTRY_ID = om2.COUNTRY_ID
                          AND orgC.ORGANIZATION_ID = om.ORGANIZATION_ID
                          AND u.USER_ID = ? AND om.ORGANIZATION_TYPE = ?
                        LIMIT 1""")
                .params(userId, ORGANIZATION_TYPE_AGENCY)
                .query((rs, i) -> new CompanyDetails(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getString(10), rs.getInt(11), rs.getInt(12), rs.getString(13),
                        rs.getInt(14) == 1, rs.getInt(15) == 1, rs.getBoolean(16)))
                .optional();
    }

    /** Legacy {@code getAgentType}: {@code TT_TS_AGENT_STAFF.POSITION} as a number, 0 when missing. */
    public int findAgentPosition(int userId) {
        return jdbc.sql("SELECT POSITION FROM TT_TS_AGENT_STAFF WHERE USER_ID = ?")
                .param(userId)
                .query(String.class)
                .list().stream().findFirst()
                .filter(p -> !p.isBlank())
                .map(p -> Integer.parseInt(p.trim()))
                .orElse(0);
    }

    /** Legacy {@code FETCH_PRODUCT_BY_GROUPID_WITHOUT_RULE}. */
    public List<PortalSessionUser.Product> findProductsOfGroup(int groupId) {
        return jdbc.sql("""
                        SELECT DISTINCT pm.CONTENT_ID, pm.PRODUCT_CODE
                        FROM TT_TS_PRODUCTS pm
                        JOIN TT_ORG_PRODUCTS_MAP op ON op.PRODUCT_ID = pm.CONTENT_ID
                        JOIN TT_ORGANIZATION om ON op.ORGANIZATION_ID = om.ORGANIZATION_ID
                        JOIN TT_USER_GROUP gm ON om.GROUP_ID = gm.GROUP_ID
                        WHERE gm.GROUP_ID = ? AND pm.STATUS = 1 AND pm.APPROVAL_STATUS = 1""")
                .param(groupId)
                .query((rs, i) -> new PortalSessionUser.Product(rs.getInt(1), rs.getString(2)))
                .list();
    }

    public record LoginAudit(Integer agencyId, String agencyCode, String agencyName, Integer agentId,
                             String agentName, String ipAddress, String browserInfo, String sessionId,
                             String instanceId) {
    }

    /** Legacy {@code saveUserLoginDetails}: one {@code TT_AGENT_LOGIN_DETAILS} row per successful login. */
    @Transactional
    public void insertLoginAudit(LoginAudit audit) {
        jdbc.sql("""
                        INSERT INTO TT_AGENT_LOGIN_DETAILS
                            (AGENCY_ID, AGENCY_CODE, AGENCY_NAME, AGENT_ID, AGENT_NAME, LOGIN_TIME,
                             IP_ADDRESS, BROWSER_INFO, SESSION_ID, INSTANCE_ID)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(audit.agencyId(), audit.agencyCode(), audit.agencyName(), audit.agentId(),
                        audit.agentName(), Timestamp.valueOf(LocalDateTime.now()), audit.ipAddress(),
                        audit.browserInfo(), audit.sessionId(), audit.instanceId())
                .update();
    }
}
