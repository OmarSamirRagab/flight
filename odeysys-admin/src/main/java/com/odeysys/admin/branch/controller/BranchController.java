package com.odeysys.admin.branch.controller;

import com.odeysys.admin.agency.dto.AgencySupplier;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchContact;
import com.odeysys.admin.branch.dto.BranchDetails;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.dto.BranchesByCountryRequest;
import com.odeysys.admin.branch.dto.CountryBranch;
import com.odeysys.admin.branch.dto.CountryPos;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.common.web.PaginatedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Branches; same paths and bodies as legacy {@code BranchControllerV2}. Only the drop-downs and what the agency
 * and operating country pages need are ported. */
@RestController
@RequestMapping("/Master2/Branch")
@RequiredArgsConstructor
public class BranchController {

    private final BranchService branchService;

    /** The branches the logged-in user works for (all of them for a super admin); status -1 means any. */
    @GetMapping("/lookup/branches")
    public List<BranchOption> branches(@AuthenticationPrincipal AdminSessionUser user,
                                       @RequestParam(defaultValue = "1") int status) {
        return branchService.branches(user, status);
    }

    @GetMapping("/{branchId}")
    public BranchDetails get(@AuthenticationPrincipal AdminSessionUser user, @PathVariable int branchId) {
        return branchService.get(user, branchId);
    }

    @GetMapping("/{branchCode}/contacts")
    public List<BranchContact> contacts(@AuthenticationPrincipal AdminSessionUser user, @PathVariable String branchCode) {
        return branchService.contacts(user, branchCode);
    }

    /** The suppliers and accounts an agency of the branch can get. */
    @GetMapping("/mappingDetails")
    public List<AgencySupplier> suppliers(@AuthenticationPrincipal AdminSessionUser user, @RequestParam String branchCode) {
        return branchService.suppliers(user, branchCode);
    }

    @PostMapping("/operatingCountry")
    public List<IdName> branchesByCountry(@RequestBody @Valid BranchesByCountryRequest request) {
        return branchService.branchesByCountry(request.operatingCountryIds());
    }

    /** Every branch of one operating country, for its pop-up. */
    @GetMapping("/operatingCountry/{operatingCountryId}")
    public PaginatedResponse<CountryBranch> branchesOfCountry(@PathVariable int operatingCountryId,
                                                              @RequestParam(required = false) Integer page,
                                                              @RequestParam(required = false) Integer size) {
        return branchService.branchesOfCountry(operatingCountryId, page, size);
    }

    /** The countries (not operating countries) in which the logged-in user has branches. */
    @GetMapping("/countryPOS-branches")
    public List<CountryPos> countryPos(@AuthenticationPrincipal AdminSessionUser user) {
        return branchService.countryPos(user);
    }
}
