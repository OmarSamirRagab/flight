package com.odeysys.portal.setting.account;

import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.file.AttachmentStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Agency account settings: website, logo and the operation passcode. Port of legacy
 * {@code AccountDetailsApplicationServiceImpl}; changes are limited to agency managers (see {@link AgentRoles}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountSettingsService {

    static final String UPDATED = "Settings updated successfully.";
    static final String UPDATE_FAILED = "An error occurred while updating settings.";
    static final String NOT_AVAILABLE = "NotAvailable";
    static final String REGENERATE_FAILED = "error updating please refresh page";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final SystemSettingService settings;
    private final AttachmentStore attachments;

    public record AgencyDetails(String agencyName, String webUrl, String passCode) {
    }

    public record PassCode(String passCode) {
    }

    public record SettingsRequest(String agencyWebsite, String logoId) {
    }

    public record Message(String message) {
    }

    /** {@code GET /v2/setting/agency-details}. */
    public AgencyDetails agencyDetails(PortalSessionUser agent) {
        record Row(String webUrl, String agencyName) {
        }
        Row row = jdbc.sql("""
                        SELECT om.WEB, gm.GROUP_NAME FROM TT_ORGANIZATION om, TT_USER_GROUP gm
                        WHERE om.ORGANIZATION_ID = ? AND gm.GROUP_ID = ?""")
                .params(agent.getAgencyCode(), Integer.valueOf(agent.getAgentId()))
                .query((rs, i) -> new Row(rs.getString(1), rs.getString(2)))
                .optional().orElse(new Row(null, null));
        return new AgencyDetails(row.agencyName(), row.webUrl(), passCode(agent.getAgencyCode()));
    }

    /** The agency's operation passcode, created on first use like legacy {@code getUserOperationPassword}. */
    private String passCode(String agencyCode) {
        if (agencyCode == null) {
            return NOT_AVAILABLE;
        }
        try {
            String current = jdbc.sql("SELECT PASS_CODE FROM TT_ORGANIZATION WHERE ORGANIZATION_ID = ?")
                    .param(agencyCode)
                    .query(String.class)
                    .list().stream().findFirst().orElse(null);
            return current != null ? current : storeNewPassCode(agencyCode);
        } catch (RuntimeException e) {
            log.error("[AccountSettingsService][passCode] agency {}", agencyCode, e);
            return null;
        }
    }

    /** {@code GET /v2/setting/regenerate-operation-passCode}. */
    @Transactional
    public PassCode regeneratePassCode(PortalSessionUser agent) {
        AgentRoles.requireAgencyManager(agent);
        if (agent.getAgencyCode() == null) {
            return new PassCode(REGENERATE_FAILED);
        }
        try {
            return new PassCode(storeNewPassCode(agent.getAgencyCode()));
        } catch (RuntimeException e) {
            log.error("[AccountSettingsService][regeneratePassCode] agency {}", agent.getAgencyCode(), e);
            return new PassCode(null);
        }
    }

    /** OTP_LENGTH digits, never starting with 0 (same range as legacy, from a secure generator). */
    private String storeNewPassCode(String agencyCode) {
        int length = settings.getRequiredInt("OTP_LENGTH");
        int min = (int) Math.pow(10, length - 1);
        int max = (int) Math.pow(10, length);
        String code = String.valueOf(RANDOM.nextInt(max - (min + 1)) + min);
        jdbc.sql("UPDATE TT_ORGANIZATION SET PASS_CODE = ? WHERE ORGANIZATION_ID = ?")
                .params(code, agencyCode)
                .update();
        return code;
    }

    /** {@code POST /v2/setting/agency-setting-action}: website, and the logo when one is given. */
    @Transactional
    public Message updateSettings(PortalSessionUser agent, SettingsRequest request) {
        AgentRoles.requireAgencyManager(agent);
        try {
            jdbc.sql("""
                            UPDATE TT_ORGANIZATION SET WEB = ?, NOTIFICATION_TYPE = 0
                            WHERE GROUP_ID = ? AND ORGANIZATION_ID = ?""")
                    .params(request.agencyWebsite(), Integer.valueOf(agent.getAgentId()), agent.getAgencyCode())
                    .update();
            if (request.logoId() != null) {
                String path = attachments.store(request.logoId(), "Agent", agent.getAgentId());
                Timestamp now = Timestamp.valueOf(LocalDateTime.now());
                jdbc.sql("DELETE FROM TT_ORG_DOCUMENTS WHERE ORGANIZATION_ID = ? AND DESCRIPTION = 'LOGO'")
                        .param(agent.getAgencyCode())
                        .update();
                jdbc.sql("""
                                INSERT INTO TT_ORG_DOCUMENTS
                                    (ORGANIZATION_ID, SEQUENCE, NAME, DOCUMENT_TYPE, DESCRIPTION, PATH, CREATED_BY,
                                     CREATION_TIME, LAST_UPDATED_BY, LAST_MOD_TIME)
                                VALUES (?, 0, ?, 1, 'LOGO', ?, ?, ?, ?, ?)""")
                        .params(agent.getAgencyCode(), path.substring(path.lastIndexOf('/') + 1), path,
                                agent.getUserId(), now, agent.getUserId(), now)
                        .update();
            }
            return new Message(UPDATED);
        } catch (RuntimeException e) {
            log.error("[AccountSettingsService][updateSettings] agency {}", agent.getAgencyCode(), e);
            return new Message(UPDATE_FAILED);
        }
    }
}
