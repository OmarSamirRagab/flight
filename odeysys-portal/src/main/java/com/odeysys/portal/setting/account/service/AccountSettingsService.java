package com.odeysys.portal.setting.account.service;

import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.file.service.AttachmentStore;
import com.odeysys.portal.setting.account.dto.AgencyDetails;
import com.odeysys.portal.setting.account.dto.Message;
import com.odeysys.portal.setting.account.dto.PassCode;
import com.odeysys.portal.setting.account.dto.SettingsRequest;
import com.odeysys.portal.setting.account.repository.AccountSettingsRepository;
import com.odeysys.portal.setting.account.repository.AccountSettingsRepository.AgencyRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final AccountSettingsRepository repository;
    private final SystemSettingService settings;
    private final AttachmentStore attachments;

    /** {@code GET /v2/setting/agency-details}. */
    public AgencyDetails agencyDetails(PortalSessionUser agent) {
        AgencyRow row = repository.findAgency(agent.getAgencyCode(), Integer.valueOf(agent.getAgentId()))
                .orElse(new AgencyRow(null, null));
        return new AgencyDetails(row.agencyName(), row.webUrl(), passCode(agent.getAgencyCode()));
    }

    /** The agency's operation passcode, created on first use like legacy {@code getUserOperationPassword}. */
    private String passCode(String agencyCode) {
        if (agencyCode == null) {
            return NOT_AVAILABLE;
        }
        try {
            String current = repository.findPassCode(agencyCode);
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
        repository.updatePassCode(code, agencyCode);
        return code;
    }

    /** {@code POST /v2/setting/agency-setting-action}: website, and the logo when one is given. */
    @Transactional
    public Message updateSettings(PortalSessionUser agent, SettingsRequest request) {
        AgentRoles.requireAgencyManager(agent);
        try {
            repository.updateWebsite(request.agencyWebsite(), Integer.valueOf(agent.getAgentId()),
                    agent.getAgencyCode());
            if (request.logoId() != null) {
                String path = attachments.store(request.logoId(), "Agent", agent.getAgentId());
                Timestamp now = Timestamp.valueOf(LocalDateTime.now());
                repository.deleteLogo(agent.getAgencyCode());
                repository.insertLogo(agent.getAgencyCode(), path.substring(path.lastIndexOf('/') + 1), path,
                        agent.getUserId(), now);
            }
            return new Message(UPDATED);
        } catch (RuntimeException e) {
            log.error("[AccountSettingsService][updateSettings] agency {}", agent.getAgencyCode(), e);
            return new Message(UPDATE_FAILED);
        }
    }
}
