package com.odeysys.admin.operatingcountry.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository.Filter;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class OperatingCountryService {

    private static final int COMPANY_STAFF = 2;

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
}
