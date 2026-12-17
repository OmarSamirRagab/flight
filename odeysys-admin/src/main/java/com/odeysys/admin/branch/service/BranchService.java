package com.odeysys.admin.branch.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.staff.model.UserType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class BranchService {

    private final BranchRepository branches;

    public List<BranchOption> branches(AdminSessionUser user, int status) {
        return branches.findOptions(status, user.getUserType() == UserType.SUPER_ADMIN ? null : user.getUserId());
    }

    /** Active and approved branches of the countries, whoever asks (as legacy). */
    public List<IdName> branchesByCountry(List<Integer> operatingCountryIds) {
        return operatingCountryIds.isEmpty() ? List.of() : branches.findUsableByCountries(operatingCountryIds);
    }
}
