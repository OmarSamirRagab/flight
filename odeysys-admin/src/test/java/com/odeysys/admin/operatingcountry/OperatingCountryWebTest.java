package com.odeysys.admin.operatingcountry;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.controller.BranchController;
import com.odeysys.admin.branch.dto.CountryBranch;
import com.odeysys.admin.branch.dto.CountryPos;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.location.controller.CountryController;
import com.odeysys.admin.location.controller.CurrencyController;
import com.odeysys.admin.location.dto.CodedRow;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.admin.operatingcountry.controller.OperatingCountryController;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryApproval;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryDetails;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRequest;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryUpdate;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the operating country pages of the frontend send them. */
@WebMvcTest(controllers = {OperatingCountryController.class, BranchController.class, CountryController.class,
        CurrencyController.class}, properties = {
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
class OperatingCountryWebTest {

    private static final String PATH = "/Admin2/operatingCountry";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OperatingCountryService service;

    @MockitoBean
    private BranchService branchService;

    @MockitoBean
    private LocationService locationService;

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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, MockHttpSession session, String body) {
        return request.session(session).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void needsASession() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH + "/100"), get(PATH + "/check-duplicate/?operatingCountryName=x"),
                post(PATH + "/"), put(PATH + "/100"), patch(PATH + "/approveOrReject"), get("/Master2/Branch/operatingCountry/100/"),
                get("/Master2/Branch/countryPOS-branches"), get("/Master2/country/searchCountry?status=1"),
                get("/Master2/currency/?status=1"))) {
            mvc.perform(request).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void sendsOneAndChecksTheName() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.get(100)).thenReturn(new OperatingCountryDetails(100, "Egypt Office", 20, 30, "", "Egypt", null));
        mvc.perform(get(PATH + "/100").session(session)).andExpect(status().isOk()).andExpect(content().string(
                "{\"operatingCountryId\":100,\"operatingCountryName\":\"Egypt Office\",\"countryId\":20,\"currencyId\":30,"
                        + "\"remarks\":\"\",\"countryName\":\"Egypt\"}"));
        when(service.get(9)).thenThrow(new NotFoundException("none"));
        mvc.perform(get(PATH + "/9").session(session)).andExpect(status().isNotFound());
        when(service.isDuplicate("Egypt", 100)).thenReturn(true);
        mvc.perform(get(PATH + "/check-duplicate/?operatingCountryName=Egypt&groupId=100").session(session))
                .andExpect(status().isOk()).andExpect(content().string("true"));
        mvc.perform(get(PATH + "/check-duplicate/?operatingCountryName=Egypt").session(session)).andExpect(content().string("false"));
    }

    @Test
    void addsAndUpdates() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(json(post(PATH + "/"), session, "{\"operatingCountryName\":\"Egypt\",\"countryId\":20,\"currencyId\":30}"))
                .andExpect(status().isCreated()).andExpect(content().string(""));
        verify(service).add(any(), eq(new OperatingCountryRequest("Egypt", 20, 30)));
        mvc.perform(json(put(PATH + "/100"), session, """
                {"operatingCountryName": "Egypt", "countryId": 20, "currencyId": 30, "approvalStatus": 0, "remarks": "x"}"""))
                .andExpect(status().isNoContent());
        verify(service).update(any(), eq(100), eq(new OperatingCountryUpdate("Egypt", 20, 30, 0, "x")));
        mvc.perform(json(patch(PATH + "/approveOrReject"), session, """
                {"operatingCountryId": 100, "operatingCountryName": "Egypt", "remarks": "x", "approvalStatus": 1}"""))
                .andExpect(status().isNoContent());
        verify(service).approveOrReject(any(), eq(new OperatingCountryApproval(100, 1, "x")));
    }

    @Test
    void refuses() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(json(post(PATH + "/"), session, "{\"operatingCountryName\":\" \"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed"))
                .andExpect(content().string(containsString("Country is required")))
                .andExpect(content().string(containsString("Currency is required")))
                .andExpect(content().string(containsString("Operating country name is required")));
        mvc.perform(json(put(PATH + "/100"), session, "{\"operatingCountryName\":\"Egypt\",\"approvalStatus\":1}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("remarks is required")));
        mvc.perform(json(patch(PATH + "/approveOrReject"), session, "{\"operatingCountryId\":100,\"approvalStatus\":0}"))
                .andExpect(status().isBadRequest());
        doThrow(new ConflictException("taken")).when(service).approveOrReject(any(), any());
        mvc.perform(json(patch(PATH + "/approveOrReject"), session, "{\"operatingCountryId\":100,\"approvalStatus\":1}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("taken"));
    }

    @Test
    void sendsTheListsOfThePage() throws Exception {
        MockHttpSession session = loggedIn();
        when(branchService.branchesOfCountry(100, 1, 10))
                .thenReturn(new PaginatedResponse<>(List.of(new CountryBranch("BRN1", "Giza", "Egypt", "Cairo")), 1));
        mvc.perform(get("/Master2/Branch/operatingCountry/100/?size=10&page=1").session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"code\":\"BRN1\",\"name\":\"Giza\",\"countryName\":\"Egypt\","
                        + "\"cityName\":\"Cairo\"}],\"total\":1}"));
        when(branchService.countryPos(any())).thenReturn(List.of(new CountryPos("Egypt", 20, "EG", List.of(new IdName(200, "Giza")))));
        mvc.perform(get("/Master2/Branch/countryPOS-branches").session(session)).andExpect(status().isOk())
                .andExpect(content().string("[{\"name\":\"Egypt\",\"id\":20,\"code\":\"EG\",\"branches\":[{\"id\":200,\"name\":\"Giza\"}]}]"));
        PaginatedResponse<CodedRow> rows = new PaginatedResponse<>(List.of(new CodedRow(20, "Egypt", "EG", 1, 1)), 1);
        String body = "{\"payload\":[{\"id\":20,\"name\":\"Egypt\",\"code\":\"EG\",\"status\":1,\"approvalStatus\":1}],\"total\":1}";
        when(locationService.countries(any(), isNull(), isNull(), eq(1), isNull(), isNull())).thenReturn(rows);
        mvc.perform(get("/Master2/country/searchCountry?status=1").session(session)).andExpect(content().string(body));
        when(locationService.currencies(any(), eq("E"), isNull(), eq(1), eq(1), eq(10))).thenReturn(rows);
        mvc.perform(get("/Master2/currency/?status=1&size=10&page=1&code=E").session(session)).andExpect(content().string(body));
    }
}
