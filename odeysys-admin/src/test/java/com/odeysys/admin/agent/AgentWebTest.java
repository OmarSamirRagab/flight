package com.odeysys.admin.agent;

import com.odeysys.admin.agency.controller.AgencyController;
import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.agent.controller.AgentController;
import com.odeysys.admin.agent.dto.AgentContact;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.agent.repository.AgentRepository.AgentFilter;
import com.odeysys.admin.agent.service.AgentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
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

import java.net.URI;
import java.util.List;
import java.util.Optional;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the agent pages of the frontend send them. */
@WebMvcTest(controllers = {AgentController.class, AgencyController.class}, properties = {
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
class AgentWebTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AgentService agentService;

    @MockitoBean
    private AgencyService agencyService;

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
        mvc.perform(get("/userManagement2/agent/?agentId=1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/userManagement2/agent/1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/userManagement2/agent/1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/userManagement2/agent/1/status")).andExpect(status().isTemporaryRedirect());
        mvc.perform(post("/Admin2/agency/search")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void search() throws Exception {
        when(agentService.search(any(), eq(new AgentFilter(201, "Mona A", "+20-1000000001", "m@x.com")), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new AgentRow(30, "Mona A", "+20-1000000001", "m@x.com", null,
                        "Agency Owner", 1, 2, 0, "", null)), 1));
        MockHttpSession session = loggedIn();
        mvc.perform(get(URI.create("/userManagement2/agent/?agentId=201&fullName=Mona%20A&phone=%2B20-1000000001"
                        + "&email=m@x.com&size=10&page=1")).session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"agentId\":30,\"agentName\":\"Mona A\","
                        + "\"contactNo\":\"+20-1000000001\",\"emailId\":\"m@x.com\",\"dateJoining\":null,"
                        + "\"position\":\"Agency Owner\",\"status\":1,\"creditLimit\":2,\"targetAmount\":0,\"docId\":\"\","
                        + "\"address\":null}],\"total\":1}"));
        mvc.perform(get("/userManagement2/agent/").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void readAndUpdate() throws Exception {
        when(agentService.get(any(), eq(30))).thenReturn(new AgentContact(30, "Mona", "+20-1000000001", "m@x.com", "+20"));
        MockHttpSession session = loggedIn();
        mvc.perform(get("/userManagement2/agent/30").session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"id\":30,\"firstName\":\"Mona\",\"mobileNo\":\"+20-1000000001\","
                        + "\"email\":\"m@x.com\",\"phoneCode\":\"+20\"}"));
        String body = "{\"firstName\":\"Mona\",\"email\":\"n@x.com\",\"mobileNo\":\"+20-1000000002\"}";
        mvc.perform(patch("/userManagement2/agent/30").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isNoContent());
        doThrow(new ConflictException("Email already exists")).when(agentService).update(any(), eq(30),
                eq(new AgentContact(null, "Mona", "+20-1000000002", "n@x.com", null)));
        mvc.perform(patch("/userManagement2/agent/30").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(body)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email already exists"));
    }

    @Test
    void changeStatus() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(patch("/userManagement2/agent/30/status").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":0}")).andExpect(status().isNoContent());
        verify(agentService).changeStatus(any(), eq(30), eq(0));
        for (String wrong : List.of("{}", "{\"status\":2}")) {
            mvc.perform(patch("/userManagement2/agent/30/status").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content(wrong)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void agencySearch() throws Exception {
        when(agencyService.search(any(), eq(new AgencySearchRequest("alp", null, null, null, null, null, 1)), isNull(),
                isNull(), isNull())).thenReturn(new PaginatedResponse<>(List.of(new AgencyRow(201, "Alpha", "AGN1", "Egypt",
                "Cairo", "Main", 1, 1)), 1));
        MockHttpSession session = loggedIn();
        mvc.perform(post("/Admin2/agency/search?").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":1,\"agencyName\":\"alp\"}")).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":201,\"name\":\"Alpha\",\"code\":\"AGN1\","
                        + "\"countryName\":\"Egypt\",\"cityName\":\"Cairo\",\"branchName\":\"Main\",\"status\":1,"
                        + "\"approvalStatus\":1}],\"total\":1}"));
        mvc.perform(post("/Admin2/agency/search").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }
}
