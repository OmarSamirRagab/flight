package com.odeysys.admin.operatingcountry.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryApproval;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryDetails;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRequest;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryUpdate;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository.Decision;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository.Filter;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class OperatingCountryService {

    static final String NAME_TAKEN = "One of the operating country with same name already exist.";

    private static final int SUPER_ADMIN = 1;
    private static final int COMPANY_STAFF = 2;
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    /** Nobody in particular has to approve it. */
    private static final int NO_APPROVER = 0;
    private static final int UNKNOWN_APPROVER = -1;

    private final OperatingCountryRepository operatingCountries;

    /** Without a positive page and size every match is returned. Company staff see only what they approve. */
    public PaginatedResponse<OperatingCountryRow> search(AdminSessionUser user, String name, Integer countryId,
                                                         int status, Integer page, Integer size) {
        Filter filter = new Filter(name, countryId, status,
                user.getUserType() == COMPANY_STAFF ? user.getUserId() : null);
        long total = operatingCountries.count(filter);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        int pageNumber = page == null ? 1 : page;
        boolean paged = size != null && size > 0 && pageNumber > 0;
        List<OperatingCountryRow> rows = paged
                ? operatingCountries.search(filter, size, (pageNumber - 1L) * size)
                : operatingCountries.search(filter, null, 0);
        return new PaginatedResponse<>(rows, total);
    }

    public OperatingCountryDetails get(int id) {
        return operatingCountries.find(id).orElseThrow(() -> notFound(id));
    }

    /** The unchanged name of {@code id} is never a duplicate. */
    public boolean isDuplicate(String name, Integer id) {
        String wanted = name.trim();
        if (id != null && get(id).operatingCountryName().equals(wanted)) {
            return false;
        }
        return operatingCountries.nameTaken(wanted, id);
    }

    /** It is closed until it is approved. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void add(AdminSessionUser user, OperatingCountryRequest request) {
        // the code comes first: its counter stays locked, so two requests cannot add the same name
        String code = operatingCountries.nextCode();
        String name = request.operatingCountryName().trim();
        if (operatingCountries.nameTaken(name, null)) {
            throw new ConflictException(NAME_TAKEN);
        }
        int approver = NO_APPROVER;
        if (user.getUserType() != SUPER_ADMIN) {
            approver = user.getApprovalId() == null ? UNKNOWN_APPROVER : user.getApprovalId();
        }
        int id = operatingCountries.insertGroup(name, user.getSiteId(), user.getUserId());
        operatingCountries.insertOrganization(code, id, request, approver, user.getUserId());
        operatingCountries.mapAirlines(request.countryId());
    }

    /** Every edit is a decision too: it approves, rejects or sends for approval, which closes the country. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void update(AdminSessionUser user, int id, OperatingCountryUpdate request) {
        lock(id);
        String name = request.operatingCountryName().trim();
        if (isDuplicate(name, id)) {
            throw new ConflictException(NAME_TAKEN);
        }
        int approvalStatus = request.approvalStatus() == null ? PENDING : request.approvalStatus();
        // company staff sign every edit
        boolean signed = approvalStatus != PENDING || user.getUserType() == COMPANY_STAFF;
        operatingCountries.updateGroup(id, name, user.getUserId());
        operatingCountries.updateOrganization(id, request.countryId(), request.currencyId(),
                signed ? Integer.valueOf(NO_APPROVER) : user.getApprovalId(), user.getUserId());
        operatingCountries.decide(id, new Decision(approvalStatus, statusFor(approvalStatus), request.remarks().trim(),
                signed ? user.getUserId() : null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void approveOrReject(AdminSessionUser user, OperatingCountryApproval request) {
        int id = request.operatingCountryId();
        lock(id);
        int approvalStatus = request.approvalStatus();
        if (approvalStatus == APPROVED && operatingCountries.nameTaken(get(id).operatingCountryName(), id)) {
            throw new ConflictException(NAME_TAKEN);
        }
        String remarks = request.remarks() == null ? "" : request.remarks().trim();
        operatingCountries.decide(id, new Decision(approvalStatus, statusFor(approvalStatus), remarks, user.getUserId()));
    }

    private void lock(int id) {
        if (!operatingCountries.lock(id)) {
            throw notFound(id);
        }
    }

    private static NotFoundException notFound(int id) {
        return new NotFoundException("Operating country with id " + id + " not found.");
    }

    private static int statusFor(int approvalStatus) {
        return approvalStatus == APPROVED ? 1 : 0;
    }
}
