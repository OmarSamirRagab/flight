package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgenciesOfBranchesRequest;
import com.odeysys.admin.agency.dto.AgencyNameAndCode;
import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.dto.AgencyStaffOption;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AgencyService {

    private static final String BY_NAME = "SortByName";
    private static final String FLIGHT_SEARCH = "flightSearch";
    private static final int ALL_BRANCHES = -11;

    private final AgencyRepository agencies;

    /** Without a positive page and size every match is returned. */
    public PaginatedResponse<AgencyRow> search(AdminSessionUser user, AgencySearchRequest filter, Integer page,
                                               Integer size, String sorted) {
        AgencyScope scope = AgencyScope.of(user);
        long total = agencies.count(filter, scope);
        if (total == 0) {
            return new PaginatedResponse<>(List.of(), 0);
        }
        boolean paged = page != null && page > 0 && size != null && size > 0;
        boolean byName = BY_NAME.equals(sorted);
        return new PaginatedResponse<>(paged
                ? agencies.search(filter, scope, byName, size, (page - 1L) * size)
                : agencies.search(filter, scope, byName, null, 0), total);
    }

    /** {@code search=flightSearch} always lists only active agencies, by name. */
    public List<AgencyOption> ofBranches(AdminSessionUser user, AgenciesOfBranchesRequest request, String sorted,
                                         String search) {
        boolean flightSearch = FLIGHT_SEARCH.equals(search);
        List<Integer> branchIds = request.branchIds() == null || request.branchIds().contains(ALL_BRANCHES)
                ? List.of() : request.branchIds();
        return agencies.findOptions(branchIds, AgencyScope.of(user),
                flightSearch || !Boolean.TRUE.equals(request.includeInactive()), flightSearch || BY_NAME.equals(sorted));
    }

    public List<AgencyNameAndCode> active(AdminSessionUser user) {
        return agencies.findOptions(List.of(), AgencyScope.of(user), true, true).stream()
                .map(agency -> new AgencyNameAndCode(agency.name(), agency.code())).toList();
    }

    public List<AgencyStaffOption> staff(AdminSessionUser user, List<Integer> agencyIds) {
        return agencies.findStaff(agencyIds, AgencyScope.of(user));
    }

    /** An agency ({@code agencyId}) that keeps its own name does not count as taken. */
    public boolean nameExists(int branchId, String name, Integer agencyId) {
        List<Integer> found = agencies.findIdsByName(branchId, name);
        return !found.isEmpty() && (agencyId == null || !found.contains(agencyId));
    }

    public List<IdName> products() {
        return agencies.findProducts();
    }
}
