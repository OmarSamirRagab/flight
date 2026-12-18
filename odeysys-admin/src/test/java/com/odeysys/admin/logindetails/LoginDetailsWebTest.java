package com.odeysys.admin.logindetails;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.logindetails.controller.LoginDetailsController;
import com.odeysys.admin.logindetails.dto.LoginDetails;
import com.odeysys.admin.logindetails.dto.LoginDetailsRequest;
import com.odeysys.admin.logindetails.service.LoginDetailsService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.excel.LegacyXls;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the Agent login details page of the frontend sends them. */
@WebMvcTest(controllers = LoginDetailsController.class, properties = {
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
class LoginDetailsWebTest {

    private static final String PATH = "/Admin2/loginDetails";
    /** Without an agency the form leaves the disabled staff list out. */
    private static final String TODAY = """
            {"agencyIds": null, "duration": 0, "type": 0, "page": 1, "size": 10}""";
    private static final String RANGE = """
            {"agencyIds": [11], "agentIds": [101], "duration": 1, "startDate": "01/01/2026", "endDate": "01/03/2026", "type": 1,
             "page": 2, "size": 10}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LoginDetailsService service;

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
        for (String path : List.of("/search", "/download")) {
            mvc.perform(post(PATH + path)).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.search(any(), eq(new LoginDetailsRequest(0, 0, null, null, null, null, false, false, 10, 1))))
                .thenReturn(new PaginatedResponse<>(List.of(new LoginDetails("Nile", "AGN11", "Amy", null, null, 2L, null)), 1));
        mvc.perform(json(post(PATH + "/search"), session, TODAY)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"agencyName\":\"Nile\",\"agencyCode\":\"AGN11\","
                        + "\"agencyStaff\":\"Amy\",\"noOfLogin\":2}],\"total\":1}"));
        when(service.search(any(), eq(new LoginDetailsRequest(1, 1, "01/01/2026", "01/03/2026", List.of(11), List.of(101), false,
                false, 10, 2)))).thenReturn(new PaginatedResponse<>(List.of(
                new LoginDetails("Nile", "AGN11", "Amy", "2026-01-03", "23:59:59", null, "1.1.1.1")), 11));
        mvc.perform(json(post(PATH + "/search"), session, RANGE)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"agencyName\":\"Nile\",\"agencyCode\":\"AGN11\","
                        + "\"agencyStaff\":\"Amy\",\"loginDate\":\"2026-01-03\",\"loginTime\":\"23:59:59\","
                        + "\"ipAddress\":\"1.1.1.1\"}],\"total\":11}"));
    }

    @Test
    void needsADurationAndAType() throws Exception {
        MockHttpSession session = loggedIn();
        for (String body : List.of("{}", "{\"duration\":0}", "{\"duration\":2,\"type\":0}", "{\"duration\":0,\"type\":2}")) {
            for (String path : List.of("/search", "/download")) {
                mvc.perform(json(post(PATH + path), session, body)).andExpect(status().isBadRequest());
            }
        }
    }

    @Test
    void downloads() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.excel(any(), any())).thenAnswer(call -> new LegacyXls("x", 25));
        mvc.perform(json(post(PATH + "/download"), session, TODAY)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("Agent_Login_Summary_Report.xls")));
        mvc.perform(json(post(PATH + "/download"), session, RANGE)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("Agent_Login_Detailed_Report.xls")));
    }
}
