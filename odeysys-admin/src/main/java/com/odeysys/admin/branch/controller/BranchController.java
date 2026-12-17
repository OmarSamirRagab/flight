package com.odeysys.admin.branch.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.dto.BranchesByCountryRequest;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Branches; same paths and bodies as legacy {@code BranchControllerV2}. Only the drop-downs are ported. */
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

    @PostMapping("/operatingCountry")
    public List<IdName> branchesByCountry(@RequestBody @Valid BranchesByCountryRequest request) {
        return branchService.branchesByCountry(request.operatingCountryIds());
    }
}
