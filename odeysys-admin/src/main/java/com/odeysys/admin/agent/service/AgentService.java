package com.odeysys.admin.agent.service;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agent.dto.AgentContact;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.agent.repository.AgentRepository;
import com.odeysys.admin.agent.repository.AgentRepository.AgentFilter;
import com.odeysys.admin.agent.repository.AgentRepository.AgentRecord;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.otp.service.ContactFormats;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.regex.Pattern;

/** Agents of the agencies, ported from legacy {@code AgentInformationApplicationServiceImpl}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    static final String INVALID_INPUT = "Invalid input data";
    static final String EMAIL_TAKEN = "Email already exists";
    static final String SUPER_ADMIN_ONLY = "Only a super admin can change an agent.";

    /** Legacy {@code InputValidation.PHONE_NUMBER_REGEX}, for the code and number without the dash. */
    private static final Pattern PHONE = Pattern.compile("^\\+(?:[0-9] ?){6,14}[0-9]$");
    private static final String AGENCY_CODE_PREFIX = "AGN";
    private static final String USER_NAME_SEPARATOR = ":";

    private final AgentRepository agents;
    private final AuditLog auditLog;
    private final TransactionTemplate transaction;

    /** What the audit log keeps of a change; legacy {@code AgentInfoChange}. */
    record ContactChange(String email, String phone) {
    }

    /** Without a positive page and size every match is returned. */
    public PaginatedResponse<AgentRow> search(AdminSessionUser user, AgentFilter filter, Integer page, Integer size) {
        AgencyScope scope = AgencyScope.of(user);
        long total = agents.count(filter, scope);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        int pageNumber = page == null ? 1 : page;
        boolean paged = size != null && size > 0 && pageNumber > 0;
        return new PaginatedResponse<>(paged
                ? agents.search(filter, scope, size, (pageNumber - 1L) * size)
                : agents.search(filter, scope, null, 0), total);
    }

    public AgentContact get(AdminSessionUser user, int id) {
        AgentRecord agent = require(user, id);
        String[] phone = agent.phone() == null ? new String[0] : agent.phone().split("-");
        return new AgentContact(id, agent.name(), agent.phone(), agent.email(), phone.length > 1 ? phone[0] : "");
    }

    public void changeStatus(AdminSessionUser user, int id, int status) {
        AgentRecord agent = require(user, id);
        transaction.executeWithoutResult(tx -> {
            agents.updateStatus(id, status);
            auditLog.record(user, status == 1 ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE, subject(id, agent), status);
        });
    }

    /** Changes the e-mail, which is also the login name, and the phone number. */
    public void update(AdminSessionUser user, int id, AgentContact request) {
        if (user.getUserType() != UserType.SUPER_ADMIN) {
            throw new ForbiddenException(SUPER_ADMIN_ONLY);
        }
        AgentRecord before = require(user, id);
        String email = request.email();
        String[] phone = phone(request);
        if (!ContactFormats.isValidEmail(email) || !PHONE.matcher(phone[0] + phone[1]).matches()) {
            throw new BadRequestException(INVALID_INPUT);
        }
        String agencyCode = agencyCode(before.userName());
        String userName = agencyCode == null ? before.userName() : agencyCode + USER_NAME_SEPARATOR + email;
        if (agents.userNameTaken(userName, id)) {
            throw new ConflictException(EMAIL_TAKEN);
        }
        String fullPhone = phone[0] + "-" + phone[1];
        try {
            transaction.executeWithoutResult(tx -> {
                agents.updateUser(id, userName, email, fullPhone);
                if (!before.agencyOwner()) {
                    agents.updateStaffContact(id, email, phone[0], phone[1]);
                } else if (agencyCode != null) {
                    agents.updateOwnerContact(agencyCode, email, fullPhone);
                }
                auditLog.recordEdit(user, subject(id, before), new ContactChange(email, fullPhone),
                        new ContactChange(before.email(), before.phone()));
            });
        } catch (DuplicateKeyException e) {
            throw new ConflictException(EMAIL_TAKEN);
        } catch (DataIntegrityViolationException e) {
            log.warn("[AgentService][update] refused by the database", e);
            throw new BadRequestException(INVALID_INPUT);
        }
    }

    private AgentRecord require(AdminSessionUser user, int id) {
        return agents.find(id, AgencyScope.of(user))
                .orElseThrow(() -> new NotFoundException("Agent with id " + id + " not found."));
    }

    private static AuditLog.Subject subject(int id, AgentRecord agent) {
        return new AuditLog.Subject(AuditModule.AGENT, id, agent.name());
    }

    /** Code and number, from {@code <code>-<number>} or from the two fields. */
    private static String[] phone(AgentContact request) {
        if (request.mobileNo() == null) {
            throw new BadRequestException(INVALID_INPUT);
        }
        String[] parts = request.mobileNo().split("-");
        return parts.length == 2 ? parts : new String[]{request.phoneCode(), request.mobileNo()};
    }

    /** Null when the login name is not {@code AGN...:<e-mail>}. */
    private static String agencyCode(String userName) {
        String[] parts = userName.split(USER_NAME_SEPARATOR);
        return parts.length > 1 && parts[0].startsWith(AGENCY_CODE_PREFIX) ? parts[0] : null;
    }
}
