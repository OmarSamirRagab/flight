package com.odeysys.admin.registration.service;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.registration.dto.RegistrationRow;
import com.odeysys.admin.registration.dto.RegistrationSearch;
import com.odeysys.admin.registration.dto.RegistrationStatusRequest;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository.Filter;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository.Registration;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

/** Requests belong to no branch: every admin user works on all of them, as in legacy. */
@Service
@RequiredArgsConstructor
public class RegistrationRequestService {

    static final String INVALID_DATE = "Request date must look like MM/dd/yyyy.";
    static final String ALREADY_APPROVED = "This registration request is already approved.";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private final RegistrationRequestRepository requests;

    public PaginatedResponse<RegistrationRow> search(RegistrationSearch search, Integer page, Integer size) {
        Filter filter = new Filter(search.agencyName(), search.contactName(), search.email(), date(search.requestDate()),
                search.status());
        return requests.search(filter, Page.of(page, size));
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim(), DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(INVALID_DATE);
        }
    }

    /** The request as a start for the agency form. */
    public AgencyDetails get(int id) {
        Registration request = requests.find(id).orElseThrow(() -> notFound(id));
        return new AgencyDetails(request.agencyName(), null, null, null, null, request.countryId(), null, request.cityId(), null,
                request.stateId(), null, false, null, orEmpty(request.poBox()), request.url(), orEmpty(request.fax()),
                phone(request.phoneCode(), request.phone()), request.address1(), request.address2(),
                new AgencyDetails.Owner(request.contactName(), request.contactEmail(),
                        phone(request.contactPhoneCode(), request.contactPhone())),
                false, false, false, null, null, null, null, null, null, null, null, null, null, null, null, null,
                request.remarks(), request.status(), null, false, null);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String phone(String code, String number) {
        if (number == null || number.isEmpty() || number.equals("-")) {
            return "";
        }
        return code == null || code.isEmpty() || code.equals("null") ? number : code + "-" + number;
    }

    /** An approved request has its agency, so it stays approved; approving it again changes nothing. */
    public void updateStatus(AdminSessionUser user, int id, RegistrationStatusRequest request) {
        if (requests.updateStatus(id, request.status(), request.remarks(), user.getUserId())) {
            return;
        }
        Registration stored = requests.find(id).orElseThrow(() -> notFound(id));
        if (!request.status().equals(stored.status())) {
            throw new ConflictException(ALREADY_APPROVED);
        }
    }

    private static NotFoundException notFound(int id) {
        return new NotFoundException("Registration request with id " + id + " not found.");
    }
}
