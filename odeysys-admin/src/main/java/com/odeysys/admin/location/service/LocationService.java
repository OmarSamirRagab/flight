package com.odeysys.admin.location.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.dto.CodedRow;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.admin.location.repository.LocationRepository;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Company staff see only what they approve, as in legacy. */
@Service
@RequiredArgsConstructor
public class LocationService {

    private static final int COMPANY_STAFF = 2;

    private final LocationRepository locations;

    public PaginatedResponse<StateRow> states(AdminSessionUser user, StateSearchRequest search, Integer page, Integer size) {
        return locations.findStates(search, approver(user), Page.of(page, size));
    }

    public PaginatedResponse<CityRow> cities(AdminSessionUser user, CitySearch search, Integer page, Integer size) {
        return locations.findCities(search, approver(user), Page.of(page, size));
    }

    public PaginatedResponse<CodedRow> countries(AdminSessionUser user, String code, String name, int status, Integer page,
                                                 Integer size) {
        return locations.findCountries(code, name, status, approver(user), Page.of(page, size));
    }

    public PaginatedResponse<CodedRow> currencies(AdminSessionUser user, String code, String name, int status, Integer page,
                                                  Integer size) {
        return locations.findCurrencies(code, name, status, approver(user), Page.of(page, size));
    }

    private static Integer approver(AdminSessionUser user) {
        return user.getUserType() == COMPANY_STAFF ? user.getUserId() : null;
    }
}
