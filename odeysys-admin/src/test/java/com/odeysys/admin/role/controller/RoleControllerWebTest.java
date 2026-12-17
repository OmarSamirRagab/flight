package com.odeysys.admin.role.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.role.dto.RoleDetails;
import com.odeysys.admin.role.dto.RolePermission;
import com.odeysys.admin.role.dto.RoleRow;
import com.odeysys.admin.role.service.RoleService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RoleController.class, properties = {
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
class RoleControllerWebTest {

    private static final String PERMISSIONS =
            "\"permissions\":[{\"name\":\"staff\",\"isView\":true,\"isEdit\":false,\"isApprove\":false}]";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private RoleService roleService;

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
        mvc.perform(get("/Admin2/role/search?status=1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(post("/Admin2/role/add").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Sales\"," + PERMISSIONS + "}")).andExpect(status().isTemporaryRedirect());
        verifyNoInteractions(roleService);
    }

    @Test
    void searchAnswersTheLegacyPage() throws Exception {
        when(roleService.search(any(), eq("sal"), eq(1), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new RoleRow(5, "Sales", 1, 1)), 1));

        mvc.perform(get("/Admin2/role/search?status=1&name=sal&size=10&page=1").session(loggedIn()))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        "{\"payload\":[{\"id\":5,\"name\":\"Sales\",\"status\":1,\"approvalStatus\":1}],\"total\":1}"));
    }

    @Test
    void getAnswersTheLegacyBodyOr404WithoutOne() throws Exception {
        when(roleService.get(5)).thenReturn(Optional.of(new RoleDetails("Sales", "",
                List.of(new RolePermission("staff", true, false, false)))));
        when(roleService.get(6)).thenReturn(Optional.empty());

        mvc.perform(get("/Admin2/role/5").session(loggedIn()))
                .andExpect(content().string("{\"name\":\"Sales\",\"remarks\":\"\"," + PERMISSIONS + "}"));
        mvc.perform(get("/Admin2/role/6").session(loggedIn()))
                .andExpect(status().isNotFound()).andExpect(content().string(""));
    }

    @Test
    void checkNameWithTheTrailingSlashOfTheFrontend() throws Exception {
        when(roleService.nameExists("Sales")).thenReturn(true);
        mvc.perform(get("/Admin2/role/checkNameIsExist/?name=Sales").session(loggedIn()))
                .andExpect(status().isOk()).andExpect(content().string("true"));
    }

    @Test
    void writesAnswerWithoutABody() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(post("/Admin2/role/add").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Sales\"," + PERMISSIONS + "}")).andExpect(status().isCreated());
        mvc.perform(post("/Admin2/role/copy").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":5,\"name\":\"Sales\"}")).andExpect(status().isCreated());
        mvc.perform(put("/Admin2/role/update/5").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sales\",\"remarks\":\"ok\",\"approvalStatus\":0," + PERMISSIONS + "}"))
                .andExpect(status().isNoContent());
        mvc.perform(patch("/Admin2/role/approvalStatus/5").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"approvalStatus\":1,\"remarks\":\"ok\"}")).andExpect(status().isNoContent());
        mvc.perform(patch("/Admin2/role/updateStatus/5").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":0}")).andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(roleService).changeStatus(any(), eq(5), eq(0));
    }

    @Test
    void invalidBodiesAreRefused() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(post("/Admin2/role/add").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sales 1\"," + PERMISSIONS + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed"));
        mvc.perform(patch("/Admin2/role/updateStatus/5").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
        mvc.perform(patch("/Admin2/role/approvalStatus/5").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"approvalStatus\":1}")).andExpect(status().isBadRequest());
        verifyNoInteractions(roleService);
    }
}
