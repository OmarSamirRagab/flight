package com.odeysys.admin.registration;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.registration.controller.RegistrationRequestController;
import com.odeysys.admin.registration.dto.RegistrationRow;
import com.odeysys.admin.registration.dto.RegistrationSearch;
import com.odeysys.admin.registration.dto.RegistrationStatusRequest;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository.Registration;
import com.odeysys.admin.registration.service.RegistrationRequestService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the registration requests page of the frontend sends them. */
@WebMvcTest(controllers = RegistrationRequestController.class, properties = {
        "odeysys.web.allowed-origins=https://admin.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class RegistrationRequestWebTest {

    private static final String PATH = "/Admin2/registrationRequest/";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RegistrationRequestService service;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession loggedIn() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(userRepository.findById(9)).thenReturn(Optional.of(user));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, AdminSessionUser.builder().userId(9).build());
        return session;
    }

    @Test
    void needsASession() throws Exception {
        mvc.perform(get(PATH + "?agencyRegistrationStatus=0")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "5")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch(PATH + "approvalStatus/5")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.search(new RegistrationSearch("Nile", null, "01/31/2026", null, 0), 1, 10)).thenReturn(new PaginatedResponse<>(
                List.of(new RegistrationRow(1, "1001", "Nile", "Adam", "2026-01-31 10:00:00.0", "a@x.com", null, 0)), 1));
        mvc.perform(get(PATH + "?size=10&page=1&agencyName=Nile&agencyRegistrationStatus=0&requestDate=01/31/2026").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":1,\"contactNumber\":\"1001\",\"agencyName\":\"Nile\","
                        + "\"contactName\":\"Adam\",\"requestDate\":\"2026-01-31 10:00:00.0\",\"email\":\"a@x.com\","
                        + "\"reason\":null,\"status\":0}],\"total\":1}"));
        mvc.perform(get(PATH + "?size=10&page=1").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void sendsTheStartOfTheAgencyForm() throws Exception {
        RegistrationRequestRepository requests = mock(RegistrationRequestRepository.class);
        when(requests.find(5)).thenReturn(Optional.of(new Registration("Nile", "Adam", "a@x.com", "+20", "1", "+20", "2", 20, 30, 40,
                "11511", null, "Street", null, null, null, 0)));
        AgencyDetails form = new RegistrationRequestService(requests).get(5);
        when(service.get(5)).thenReturn(form);
        mvc.perform(get(PATH + "5").session(loggedIn())).andExpect(status().isOk()).andExpect(content().json("""
                {"name": "Nile", "countryId": 20, "stateId": 30, "cityId": 40, "branchId": null, "iata": false,
                 "postOffice": "11511", "faxNumber": "", "phoneNumber": "+20-2", "address1": "Street", "importPNROption": null,
                 "agencyOwner": {"contactPerson": "Adam", "email": "a@x.com", "phoneNumber": "+20-1"},
                 "registrationRequestStatus": 0, "refundAllowed": false, "paymentSetting": null}"""));
    }

    @Test
    void changesTheStatus() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(patch(PATH + "approvalStatus/5").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"status\":1}"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(service).updateStatus(any(), eq(5), eq(new RegistrationStatusRequest(null, 1)));
        for (String body : List.of("{}", "{\"status\":0}", "{\"status\":4}", "{\"status\":3,\"remarks\":\"" + "x".repeat(501) + "\"}")) {
            mvc.perform(patch(PATH + "approvalStatus/5").session(session).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        doThrow(new ConflictException("approved")).when(service).updateStatus(any(), eq(6), any());
        mvc.perform(patch(PATH + "approvalStatus/6").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"status\":3}"))
                .andExpect(status().isConflict());
    }
}
