package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRequest.Payment;
import com.odeysys.admin.agency.model.AgencyForm;
import com.odeysys.admin.agency.model.AgencyForm.StoredFile;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository.Owner;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.Organization;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.ReissueAccount;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository.StoredDocument;
import com.odeysys.admin.agency.repository.AgencyFormRepository;
import com.odeysys.admin.agency.repository.AgencyFormRepository.Approval;
import com.odeysys.admin.agency.repository.AgencyFormRepository.Wallet;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditAction;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.audit.AuditModule;
import com.odeysys.admin.common.web.RepeatedRequests;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import com.odeysys.common.security.password.PasswordGenerator;
import com.odeysys.common.security.password.PasswordHistoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Adds and changes an agency with everything on its form. E-mails follow the commit; one that fails undoes nothing. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgencyFormService {

    static final String UNKNOWN_BRANCH = "Please select one of your branches.";
    static final String NAME_TAKEN = "An agency with this name already exists in the branch.";
    static final String EMAIL_TAKEN = "Email already exists";
    static final String OWNER_EMAIL = "Only a super admin can change the e-mail of the agency owner, which is their login.";
    static final String INVALID_APPROVAL = "Approval status must be 0, 1 or 2.";
    static final String NOT_SAVED = "The agency could not be saved. Please check the values you entered.";

    private static final String TYPE = "AGENCY";
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;

    private final AgencyFormReader reader;
    private final AgencyFiles files;
    private final AgencyRepository agencies;
    private final AgencyDetailsRepository details;
    private final AgencyApprovalRepository approvals;
    private final AgencyFormRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordHistoryService passwordHistory;
    private final AuditLog auditLog;
    private final AgencyMailer mailer;
    private final RepeatedRequests repeatedRequests;
    private final TransactionTemplate transaction;

    // ---------------------------------------------------------------- add

    /** The agency and the login of its owner stay closed until the agency is approved. */
    public void add(AdminSessionUser user, AgencyRequest request, String idempotencyKey) {
        AgencyForm form = reader.readNew(request);
        String branchName = requireBranch(user, request.branchId());
        requireFreeName(request, null);
        repeatedRequests.refuseRepeated(idempotencyKey);
        List<StoredFile> stored = files.store(request, branchName, Set.of());
        String password = PasswordGenerator.generate();
        // Counted in its own transaction, so that other new agencies do not wait for this one.
        String code = Objects.requireNonNull(transaction.execute(tx -> repository.nextCode()));

        AgencyOption agency = save(() -> insert(user, form, stored, code, password));
        mailer.sendCreated(form.owner(), agency, password);
    }

    private AgencyOption insert(AdminSessionUser user, AgencyForm form, List<StoredFile> stored, String code,
                                String password) {
        AgencyRequest request = form.request();
        Integer approver = approver(user);
        int id = repository.insertGroup(request, user.getSiteId(), user.getUserId());
        repository.insertOrganization(code, id, form, approver, user.getUserId());
        Payment payment = request.paymentSetting();
        repository.insertFinance(code, request, newWallet(payment), user.getUserId());
        repository.insertLists(code, form, stored, user.getUserId());
        repository.insertSearchLimit(code, request.searchResultLimitIsEnabled());
        int ownerId = repository.insertOwner(code, id, form.owner(), passwordEncoder.encode(password), approver);
        passwordHistory.record(ownerId, password);

        AgencyOption agency = new AgencyOption(id, request.name().trim(), code);
        auditLog.recordNewCode(user, subject(agency), code);
        oldLogFields(form).forEach((field, value) -> auditLog.recordFieldInOldLog(user, TYPE, id, field, null, value));
        return agency;
    }

    private static Wallet newWallet(Payment payment) {
        return new Wallet(payment.creditLimit(), payment.creditLimit(), LocalDateTime.now().plusDays(payment.creditTerm()));
    }

    // ---------------------------------------------------------------- change

    /** Replaces everything on the form. {@code approvalStatus} 0 closes the agency until it is approved again. */
    public void update(AdminSessionUser user, int id, AgencyRequest request) {
        Organization before = details.find(id, AgencyScope.of(user))
                .orElseThrow(() -> new NotFoundException("Agency with id " + id + " not found."));
        AgencyForm form = reader.read(request);
        Integer decision = request.approvalStatus();
        if (decision == null || decision < PENDING || decision > REJECTED) {
            throw new BadRequestException(INVALID_APPROVAL);
        }
        String branchName = requireBranch(user, request.branchId());
        if (!request.name().trim().equals(before.name()) || !Objects.equals(request.branchId(), before.branchId())) {
            requireFreeName(request, id);
        }
        Optional<Owner> owner = approvals.findOwner(before.code());
        owner.ifPresent(login -> requireOwnerEmail(user, before.code(), login.userId(), form.owner().email()));
        Set<String> existing = details.findDocuments(before.code()).stream().map(StoredDocument::path)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<StoredFile> stored = files.store(request, branchName, existing);

        AgencyOption agency = new AgencyOption(id, request.name().trim(), before.code());
        save(() -> {
            replace(user, before, agency, form, stored, owner);
            return agency;
        });
        if (decision == REJECTED) {
            owner.ifPresent(login -> mailer.sendRejected(
                    new Owner(login.userId(), form.owner().name(), form.owner().email()), agency));
        }
    }

    private void replace(AdminSessionUser user, Organization before, AgencyOption agency, AgencyForm form,
                         List<StoredFile> stored, Optional<Owner> owner) {
        AgencyRequest request = form.request();
        String code = agency.code();
        // Locks the wallet first: bookings and top-ups wait until the new balances are stored.
        Optional<AgencyFormRepository.StoredWallet> wallet = repository.lockWallet(code);
        Map<String, Object> old = snapshot(agency.id(), code);
        List<Integer> keptReissue = request.autoReissueEnabled() ? form.reissueCredentialIds() : storedReissue(code);

        int decision = request.approvalStatus();
        int status = decision == APPROVED ? 1 : 0;
        repository.updateGroup(agency.id(), request, user.getUserId());
        repository.updateOrganization(code, form, new Approval(decision, status, request.remarks(), approver(user)),
                user.getUserId());
        if (wallet.isPresent()) {
            repository.updateFinance(code, request, changedWallet(wallet.get(), request.paymentSetting()), user.getUserId());
        } else {
            repository.insertFinance(code, request, newWallet(request.paymentSetting()), user.getUserId());
        }
        repository.deleteLists(code);
        repository.insertLists(code, new AgencyForm(request, form.contacts(), form.bankAccounts(), form.targets(),
                form.paymentOptions(), form.productIds(), form.suppliers(), form.pccs(), form.blueScreenCredentialIds(),
                keptReissue), stored, user.getUserId());
        repository.updateSearchLimit(code, request.searchResultLimitIsEnabled());
        owner.ifPresentOrElse(login -> repository.updateOwner(login.userId(), code, form.owner(), status),
                () -> log.warn("[AgencyFormService][update] agency {} has no owner login", code));
        if (decision == APPROVED) {
            approvals.assignDefaultClassification(agency.id(), user.getUserId());
        }
        audit(user, before, agency, form, old);
    }

    /**
     * What is owed stays owed: a new credit limit leaves the limit less the outstanding amount, and the top-ups. Terms
     * that have passed start again today; new terms are added to a date still to come.
     */
    static Wallet changedWallet(AgencyFormRepository.StoredWallet stored, Payment payment) {
        // Whole seconds, as the column: terms of 0 days must not be rounded up to a moment still to come.
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime due = stored.termsDate() == null ? now : stored.termsDate();
        if (!due.isAfter(now)) {
            due = now.plusDays(payment.creditTerm());
        } else if (payment.creditTerm() != stored.terms() && payment.creditTerm() > 0) {
            due = due.plusDays(payment.creditTerm());
        }
        if (payment.creditLimit().compareTo(stored.creditLimit()) == 0) {
            return new Wallet(stored.creditBalance(), stored.walletAmount(), due);
        }
        BigDecimal creditBalance = payment.creditLimit().subtract(stored.outstanding());
        return new Wallet(creditBalance, creditBalance.add(stored.topUpBalance()), due);
    }

    private List<Integer> storedReissue(String code) {
        return details.findReissueAccounts(code).stream()
                .filter(account -> ReissueSuppliers.autoReissueAllowed(account.supplierName()))
                .map(ReissueAccount::credentialId).toList();
    }

    /** The owner logs in with {@code <agency code>:<e-mail>}, so a new e-mail is a new login name. */
    private void requireOwnerEmail(AdminSessionUser user, String code, int ownerId, String email) {
        boolean unchanged = details.findContacts(code).stream()
                .anyMatch(contact -> Boolean.TRUE.equals(contact.owner()) && email.equalsIgnoreCase(contact.email()));
        if (unchanged) {
            return;
        }
        if (user.getUserType() != UserType.SUPER_ADMIN) {
            throw new ForbiddenException(OWNER_EMAIL);
        }
        if (repository.loginTaken(code, email, ownerId)) {
            throw new ConflictException(EMAIL_TAKEN);
        }
    }

    // ---------------------------------------------------------------- audit

    private void audit(AdminSessionUser user, Organization before, AgencyOption agency, AgencyForm form,
                       Map<String, Object> old) {
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("current", snapshot(agency.id(), agency.code()));
        changes.put("old", old);
        auditLog.record(user, AuditAction.EDIT, subject(agency), changes);
        int decision = form.request().approvalStatus();
        if (decision != PENDING) {
            auditLog.record(user, decision == APPROVED ? AuditAction.APPROVE : AuditAction.REJECT, subject(agency),
                    decision == APPROVED ? 1 : 0);
        }
        Map<String, String> oldFields = new LinkedHashMap<>();
        oldFields.put("groupName", before.name());
        oldFields.put("address", before.address1());
        oldFields.put("zipcode", before.zip());
        oldFields.put("phone", before.phone());
        oldLogFields(form).forEach((field, value) -> {
            String oldValue = String.valueOf(oldFields.get(field));
            if (!oldValue.equals(value)) {
                auditLog.recordFieldInOldLog(user, TYPE, agency.id(), field, oldValue, value);
            }
        });
    }

    /** The agency as stored, without its bank accounts. */
    private Map<String, Object> snapshot(int id, String code) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("organization", details.find(id, new AgencyScope(null)).orElse(null));
        snapshot.put("financial", details.findFinance(code).orElse(null));
        snapshot.put("contacts", details.findContacts(code));
        snapshot.put("payment", details.findPaymentOptions(code));
        snapshot.put("products", details.findProductIds(code));
        snapshot.put("supplier", details.findFlightSuppliers(code));
        snapshot.put("pcc", details.findPccs(code));
        snapshot.put("reissue", details.findReissueAccounts(code));
        return snapshot;
    }

    private static Map<String, String> oldLogFields(AgencyForm form) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("groupName", form.request().name().trim());
        fields.put("address", String.valueOf(form.request().address1()));
        fields.put("zipcode", String.valueOf(form.request().postOffice()));
        fields.put("phone", String.valueOf(form.request().phoneNumber()));
        return fields;
    }

    private static AuditLog.Subject subject(AgencyOption agency) {
        return new AuditLog.Subject(AuditModule.AGENCY, agency.id(), agency.name());
    }

    // ---------------------------------------------------------------- helpers

    private String requireBranch(AdminSessionUser user, int branchId) {
        return repository.findBranchName(branchId, AgencyScope.of(user))
                .orElseThrow(() -> new BadRequestException(UNKNOWN_BRANCH));
    }

    private void requireFreeName(AgencyRequest request, Integer ownId) {
        if (agencies.findIdsByName(request.branchId(), request.name().trim()).stream().anyMatch(id -> !id.equals(ownId))) {
            throw new ConflictException(NAME_TAKEN);
        }
    }

    /** Who has to approve what this user saves; nobody for a super admin. */
    private static Integer approver(AdminSessionUser user) {
        return user.getUserType() == UserType.SUPER_ADMIN ? Integer.valueOf(0) : user.getApprovalId();
    }

    private AgencyOption save(Supplier<AgencyOption> change) {
        try {
            return transaction.execute(tx -> change.get());
        } catch (DuplicateKeyException e) {
            log.warn("[AgencyFormService][save] duplicate", e);
            throw new ConflictException(NOT_SAVED);
        } catch (DataIntegrityViolationException e) {
            log.warn("[AgencyFormService][save] refused by the database", e);
            throw new BadRequestException(NOT_SAVED);
        }
    }
}
