package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AgencyService {

    private static final String BY_NAME = "SortByName";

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
}
