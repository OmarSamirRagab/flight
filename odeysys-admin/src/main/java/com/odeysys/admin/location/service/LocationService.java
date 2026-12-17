package com.odeysys.admin.location.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.admin.location.repository.LocationRepository;
import com.odeysys.admin.location.repository.LocationRepository.Page;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Without a positive size every match is returned. Company staff see only what they approve, as in legacy. */
@Service
@RequiredArgsConstructor
public class LocationService {

    private static final int COMPANY_STAFF = 2;

    private final LocationRepository locations;

    public PaginatedResponse<StateRow> states(AdminSessionUser user, StateSearchRequest search, Integer page, Integer size) {
        return locations.findStates(search, approver(user), page(page, size));
    }

    public PaginatedResponse<CityRow> cities(AdminSessionUser user, CitySearch search, Integer page, Integer size) {
        return locations.findCities(search, approver(user), page(page, size));
    }

    private static Integer approver(AdminSessionUser user) {
        return user.getUserType() == COMPANY_STAFF ? user.getUserId() : null;
    }

    private static Page page(Integer page, Integer size) {
        int number = page == null ? 1 : page;
        return size != null && size > 0 && number > 0 ? new Page(size, (number - 1L) * size) : new Page(null, 0);
    }
}
