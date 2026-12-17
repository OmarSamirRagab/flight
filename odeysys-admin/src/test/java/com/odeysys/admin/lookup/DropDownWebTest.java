package com.odeysys.admin.lookup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.controller.BranchController;
import com.odeysys.admin.branch.dto.BranchContact;
import com.odeysys.admin.branch.dto.BranchDetails;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.location.controller.CityController;
import com.odeysys.admin.location.controller.StateController;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.admin.lookup.controller.LookupController;
import com.odeysys.admin.lookup.dto.PaymentModeOption;
import com.odeysys.admin.lookup.dto.UserTypeOption;
import com.odeysys.admin.lookup.service.LookupService;
import com.odeysys.admin.operatingcountry.controller.OperatingCountryController;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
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

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The drop-down calls exactly as the staff and agency pages of the frontend send them. */
@WebMvcTest(controllers = {LookupController.class, OperatingCountryController.class, BranchController.class,
        StateController.class, CityController.class}, properties = {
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
class DropDownWebTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LookupService lookupService;

    @MockitoBean
    private OperatingCountryService operatingCountryService;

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

    @Test
    void needsASession() throws Exception {
        for (String path : List.of("/Admin2/lookup/userTypeList", "/Admin2/lookup/userRoles",
                "/Admin2/operatingCountry/?status=1", "/Master2/Branch/lookup/branches?status=1",
                "/Master2/Branch/201", "/Master2/Branch/B2/contacts", "/Master2/Branch/mappingDetails?branchCode=B2",
                "/Master2/city/searchCity?status=1", "/Admin2/lookup/paymentModes")) {
            mvc.perform(get(path)).andExpect(status().isTemporaryRedirect());
        }
        mvc.perform(post("/Master2/state/search?status=1")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void lookups() throws Exception {
        when(lookupService.userTypes(any())).thenReturn(List.of(new UserTypeOption(4, "StaffUser")));
        when(lookupService.userRoles()).thenReturn(List.of(new IdName(2, "Sales")));
        MockHttpSession session = loggedIn();
        mvc.perform(get("/Admin2/lookup/userTypeList").session(session))
                .andExpect(content().string("[{\"id\":4,\"value\":\"StaffUser\"}]"));
        mvc.perform(get("/Admin2/lookup/userRoles").session(session))
                .andExpect(content().string("[{\"id\":2,\"name\":\"Sales\"}]"));
    }

    @Test
    void agencyForm() throws Exception {
        MockHttpSession session = loggedIn();
        when(lookupService.paymentModes()).thenReturn(List.of(new PaymentModeOption(1, "Cash", false, null, false, 3, true, List.of())));
        mvc.perform(get("/Admin2/lookup/paymentModes").session(session)).andExpect(content().string("[{\"id\":1,\"name\":\"Cash\","
                + "\"paymentGateway\":false,\"surchargePercent\":null,\"bankCharge\":false,\"usageScope\":3,"
                + "\"supportsAllCurrencies\":true,\"supportedCurrencies\":[]}]"));
        when(branchService.get(any(), eq(201))).thenReturn(new BranchDetails(201, "B2", "Cairo", 20, "Egypt", "Cairo", 1));
        mvc.perform(get("/Master2/Branch/201").session(session)).andExpect(content().string("{\"branchId\":201,\"branchCode\":\"B2\","
                + "\"branchName\":\"Cairo\",\"countryId\":20,\"countryName\":\"Egypt\",\"cityName\":\"Cairo\",\"approvalStatus\":1}"));
        when(branchService.get(any(), eq(9))).thenThrow(new NotFoundException("none"));
        mvc.perform(get("/Master2/Branch/9").session(session)).andExpect(status().isNotFound());
        when(branchService.contacts(any(), eq("B2"))).thenReturn(List.of(new BranchContact("Desk", "d@x.com", "1")));
        mvc.perform(get("/Master2/Branch/B2/contacts").session(session))
                .andExpect(content().string("[{\"name\":\"Desk\",\"email\":\"d@x.com\",\"phoneNumber\":\"1\"}]"));
        when(branchService.suppliers(any(), eq("B2"))).thenReturn(List.of());
        mvc.perform(get("/Master2/Branch/mappingDetails?branchCode=B2").session(session)).andExpect(content().string("[]"));
    }

    @Test
    void statesAndCities() throws Exception {
        MockHttpSession session = loggedIn();
        when(locationService.states(any(), eq(new StateSearchRequest(null, null, 20, 1)), isNull(), isNull()))
                .thenReturn(new PaginatedResponse<>(List.of(new StateRow(30, "CAI", "Cairo", "Egypt", 20, 1, 1)), 1));
        mvc.perform(post("/Master2/state/search?status=1").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":1,\"countryId\":20}")).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":30,\"code\":\"CAI\",\"name\":\"Cairo\",\"countryName\":\"Egypt\","
                        + "\"countryId\":20,\"approvalStatus\":1,\"status\":1}],\"total\":1}"));
        mvc.perform(post("/Master2/state/search").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"countryId\":20}")).andExpect(status().isBadRequest());
        when(locationService.cities(any(), eq(new CitySearch(30, null, null, null, null, 1)), isNull(), isNull()))
                .thenReturn(new PaginatedResponse<>(List.of(new CityRow(41, "Cairo", "Egypt", "CAI", 1, 1)), 1));
        mvc.perform(get("/Master2/city/searchCity?status=1&stateId=30").session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"cityId\":41,\"cityName\":\"Cairo\",\"countryName\":\"Egypt\","
                        + "\"cityCode\":\"CAI\",\"status\":1,\"approvalStatus\":1}],\"total\":1}"));
        mvc.perform(get("/Master2/city/searchCity").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void operatingCountries() throws Exception {
        when(operatingCountryService.search(any(), isNull(), isNull(), eq(1), isNull(), isNull()))
                .thenReturn(new PaginatedResponse<>(List.of(new OperatingCountryRow(100, "Egypt Office", 20, 1, "Egypt",
                        null, 1, "Egypt Office(Egypt)")), 1));
        MockHttpSession session = loggedIn();
        mvc.perform(get("/Admin2/operatingCountry/?status=1").session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"operatingCountryId\":100,"
                        + "\"operatingCountryName\":\"Egypt Office\",\"countryId\":20,\"status\":1,"
                        + "\"countryName\":\"Egypt\",\"approvalStatus\":1,\"groupedName\":\"Egypt Office(Egypt)\"}],"
                        + "\"total\":1}"));
        mvc.perform(get("/Admin2/operatingCountry/").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void branches() throws Exception {
        when(branchService.branches(any(), eq(1))).thenReturn(List.of(new BranchOption("Cairo", "B2", 201)));
        when(branchService.branchesByCountry(List.of(100))).thenReturn(List.of(new IdName(201, "Cairo")));
        MockHttpSession session = loggedIn();
        for (String path : List.of("/Master2/Branch/lookup/branches?status=1", "/Master2/Branch/lookup/branches")) {
            mvc.perform(get(path).session(session)).andExpect(status().isOk())
                    .andExpect(content().string("[{\"name\":\"Cairo\",\"code\":\"B2\",\"id\":201}]"));
        }
        mvc.perform(post("/Master2/Branch/operatingCountry/").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatingCountryIds\":[100]}")).andExpect(status().isOk())
                .andExpect(content().string("[{\"id\":201,\"name\":\"Cairo\"}]"));
        mvc.perform(post("/Master2/Branch/operatingCountry/").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }
}
