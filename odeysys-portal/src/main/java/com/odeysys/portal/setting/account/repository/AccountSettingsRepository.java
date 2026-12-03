package com.odeysys.portal.setting.account.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/** SQL of the agency account settings: website, logo and the operation passcode. */
@Repository
@RequiredArgsConstructor
public class AccountSettingsRepository {

    private final JdbcClient jdbc;

    public record AgencyRow(String webUrl, String agencyName) {
    }

    public Optional<AgencyRow> findAgency(String agencyCode, Integer groupId) {
        return jdbc.sql("""
                        SELECT om.WEB, gm.GROUP_NAME FROM TT_ORGANIZATION om, TT_USER_GROUP gm
                        WHERE om.ORGANIZATION_ID = ? AND gm.GROUP_ID = ?""")
                .params(agencyCode, groupId)
                .query((rs, i) -> new AgencyRow(rs.getString(1), rs.getString(2)))
                .optional();
    }

    /** Current passcode of the agency; null when none. */
    public String findPassCode(String agencyCode) {
        return jdbc.sql("SELECT PASS_CODE FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                .param(agencyCode)
                .query(String.class)
                .list().stream().findFirst().orElse(null);
    }

    public void updatePassCode(String code, String agencyCode) {
        jdbc.sql("UPDATE TT_ORGANIZATION SET PASS_CODE = ? WHERE ORGANIZATION_ID = ?")
                .params(code, agencyCode)
                .update();
    }

    public void updateWebsite(String agencyWebsite, Integer groupId, String agencyCode) {
        jdbc.sql("""
                        UPDATE TT_ORGANIZATION SET WEB = ?, NOTIFICATION_TYPE = 0
                        WHERE GROUP_ID = ? AND ORGANIZATION_ID = ?""")
                .params(agencyWebsite, groupId, agencyCode)
                .update();
    }

    public void deleteLogo(String agencyCode) {
        jdbc.sql("DELETE FROM TT_ORG_DOCUMENTS WHERE ORGANIZATION_ID = ? AND DESCRIPTION = 'LOGO'")
                .param(agencyCode)
                .update();
    }

    public void insertLogo(String agencyCode, String name, String path, Integer userId, Timestamp now) {
        jdbc.sql("""
                        INSERT INTO TT_ORG_DOCUMENTS
                            (ORGANIZATION_ID, SEQUENCE, NAME, DOCUMENT_TYPE, DESCRIPTION, PATH, CREATED_BY,
                             CREATION_TIME, LAST_UPDATED_BY, LAST_MOD_TIME)
                        VALUES (?, 0, ?, 1, 'LOGO', ?, ?, ?, ?, ?)""")
                .params(agencyCode, name, path, userId, now, userId, now)
                .update();
    }
}
