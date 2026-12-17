package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyApprovalRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalResult;
import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository.Owner;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Opens or closes an agency and the login of its owner. The owner is told by e-mail after the change is committed; a
 * mail that fails does not undo it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgencyApprovalService {

    static final String NOT_UPDATED = "Agency cannot be updated. Please try again.";

    private static final int APPROVED = 1;

    private final AgencyRepository agencies;
    private final AgencyApprovalRepository approvals;
    private final AuditLog auditLog;
    private final AgencyMailer mailer;
    private final TransactionTemplate transaction;

    public AgencyApprovalResult approveOrReject(AdminSessionUser user, AgencyApprovalRequest request) {
        AgencyOption agency = agencies.findByCode(request.code(), AgencyScope.of(user))
                .orElseThrow(() -> new NotFoundException("Agency with code " + request.code() + " not found."));
        boolean approved = request.approvalStatus() == APPROVED;
        Optional<Owner> owner = approvals.findOwner(agency.code());
        try {
            transaction.executeWithoutResult(status -> store(user, agency, owner, request));
        } catch (DataIntegrityViolationException e) {
            log.warn("[AgencyApprovalService][approveOrReject] refused by the database", e);
            throw new BadRequestException(NOT_UPDATED);
        }
        owner.ifPresentOrElse(found -> {
            if (approved) {
                mailer.sendApproved(found);
            } else {
                mailer.sendRejected(found, agency);
            }
        }, () -> log.warn("[AgencyApprovalService][approveOrReject] agency {} has no owner login", agency.code()));
        return new AgencyApprovalResult("Agency " + (approved ? "Approved" : "Rejected") + " Successfully!!", true);
    }

    private void store(AdminSessionUser user, AgencyOption agency, Optional<Owner> owner, AgencyApprovalRequest request) {
        boolean approved = request.approvalStatus() == APPROVED;
        int status = approved ? 1 : 0;
        String remarks = request.remarks() == null ? "" : request.remarks().trim();
        approvals.decide(agency.code(), request.approvalStatus(), status, remarks, user.getUserId());
        owner.ifPresent(found -> approvals.updateOwnerStatus(found.userId(), status));
        if (approved) {
            approvals.assignDefaultClassification(agency.id(), user.getUserId());
        }
        auditLog.record(user, approved ? AuditAction.APPROVE : AuditAction.REJECT,
                new AuditLog.Subject(AuditModule.AGENCY, agency.id(), agency.name()), status);
        auditLog.recordApprovalInOldLog(user, approved, "AGENCY", agency.id(), agency.name());
    }
}
