package com.odeysys.admin.branch.service;

import com.odeysys.admin.agency.dto.AgencySupplier;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.service.BranchSuppliers;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchContact;
import com.odeysys.admin.branch.dto.BranchDetails;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.dto.CountryBranch;
import com.odeysys.admin.branch.dto.CountryPos;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.staff.model.UserType;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class BranchService {

    private final BranchRepository branches;
    private final AgencyDetailsRepository organizations;
    private final BranchSuppliers branchSuppliers;

    public List<BranchOption> branches(AdminSessionUser user, int status) {
        return branches.findOptions(status, user.getUserType() == UserType.SUPER_ADMIN ? null : user.getUserId());
    }

    public BranchDetails get(AdminSessionUser user, int branchId) {
        return branches.find(branchId, AgencyScope.of(user))
                .orElseThrow(() -> new NotFoundException("Branch with id " + branchId + " not found."));
    }

    public List<BranchContact> contacts(AdminSessionUser user, String branchCode) {
        requireBranch(user, branchCode);
        return organizations.findContacts(branchCode).stream()
                .map(contact -> new BranchContact(contact.name(), contact.email(), contact.phone())).toList();
    }

    /** The flight suppliers and accounts the branch can give to an agency. */
    public List<AgencySupplier> suppliers(AdminSessionUser user, String branchCode) {
        requireBranch(user, branchCode);
        return branchSuppliers.of(branchCode);
    }

    private void requireBranch(AdminSessionUser user, String branchCode) {
        if (!branches.exists(branchCode, AgencyScope.of(user))) {
            throw new NotFoundException("Branch with code " + branchCode + " not found.");
        }
    }

    /** Active and approved branches of the countries, whoever asks (as legacy). */
    public List<IdName> branchesByCountry(List<Integer> operatingCountryIds) {
        return operatingCountryIds.isEmpty() ? List.of() : branches.findUsableByCountries(operatingCountryIds);
    }

    public PaginatedResponse<CountryBranch> branchesOfCountry(int operatingCountryId, Integer page, Integer size) {
        return branches.findByCountry(operatingCountryId, Page.of(page, size));
    }

    public List<CountryPos> countryPos(AdminSessionUser user) {
        return branches.findCountryPos(AgencyScope.of(user));
    }
}
