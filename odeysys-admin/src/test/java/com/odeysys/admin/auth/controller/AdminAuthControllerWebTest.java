package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.dto.AdminLoginResponse;
import com.odeysys.admin.auth.dto.LoggedUserResponse;
import com.odeysys.admin.auth.dto.MenuItem;
import com.odeysys.admin.auth.dto.MenuPermission;
import com.odeysys.admin.auth.dto.MenuTab;
import com.odeysys.admin.auth.dto.SubMenuItem;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.service.AdminLoginService;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.UnauthorizedException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AdminAuthController.class, properties = {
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
class AdminAuthControllerWebTest {

    private static final String LOGIN_BODY =
            "{\"userName\":\"admin1\",\"password\":\"secret\",\"userDeviceFingerPrint\":\"fp\",\"selectedSite\":\"x\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AdminLoginService loginService;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession loggedIn() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(userRepository.findById(9)).thenReturn(Optional.of(user));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, AdminSessionUser.builder()
                .userId(9).userType(2).userAlias("admin1").userName("Ann Lee").build());
        return session;
    }

    @Test
    void loginAnswersTheLegacyShapeWithoutNulls() throws Exception {
        when(loginService.login(any(), any())).thenReturn(AdminLoginResponse.loggedIn("S1"));

        mvc.perform(post("/Admin2/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        "{\"viewForm\":\"redirect:/Dashboard/dashboard\",\"otpLength\":0,\"sessionId\":\"S1\"}", true));
    }

    @Test
    void refusedLoginIs401WithTheMessage() throws Exception {
        when(loginService.login(any(), any()))
                .thenThrow(new UnauthorizedException("Invalid credentials, Please try again."));

        mvc.perform(post("/Admin2/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid credentials, Please try again."));
    }

    @Test
    void expiredPasswordIs403() throws Exception {
        when(loginService.login(any(), any())).thenThrow(new ForbiddenException("expired"));

        mvc.perform(post("/Admin2/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("expired"));
    }

    @Test
    void missingPasswordIs400() throws Exception {
        mvc.perform(post("/Admin2/loginAction").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"admin1\"}"))
                .andExpect(status().isBadRequest());
        verify(loginService, never()).login(any(), any());
    }

    @Test
    void userDetailsWithoutSessionIsTheLegacySessionExpiredAnswer() throws Exception {
        mvc.perform(get("/Admin2/userDetails"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(jsonPath("$.message").value("Session has been expired. Please login again"));
    }

    @Test
    void userDetailsKeepsLegacyFieldsAndNulls() throws Exception {
        MockHttpSession session = loggedIn();
        when(loginService.userDetails(any()))
                .thenReturn(new LoggedUserResponse(9, -1, "admin1", "Ann Lee", "ann@example.com", null, 2));

        mvc.perform(get("/Admin2/userDetails").session(session))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"userId\":9,\"roleId\":-1,\"userName\":\"admin1\",\"name\":\"Ann Lee\","
                        + "\"email\":\"ann@example.com\",\"phoneNumber\":null,\"userType\":2}", true));
    }

    @Test
    void menuPermissionsUseTheLegacyKeys() throws Exception {
        MockHttpSession session = loggedIn();
        when(loginService.menuPermissions(any())).thenReturn(List.of(new MenuItem("master", 1, List.of(
                new SubMenuItem("flight", 1, List.of(
                        new MenuTab("airline", 1, new MenuPermission(true, false, false))))))));

        mvc.perform(get("/Admin2/userRolePermission").session(session))
                .andExpect(status().isOk())
                .andExpect(content().json("[{\"key\":\"master\",\"index\":1,\"submenuItems\":[{\"key\":\"flight\","
                        + "\"index\":1,\"tabs\":[{\"key\":\"airline\",\"index\":1,\"permissions\":"
                        + "{\"isView\":true,\"isEdit\":false,\"isApprove\":false}}]}]}]", true));
    }

    @Test
    void logoutNeedsASession() throws Exception {
        mvc.perform(get("/Admin2/logout")).andExpect(status().isTemporaryRedirect());

        mvc.perform(get("/Admin2/logout").session(loggedIn())).andExpect(status().isOk());
        verify(loginService).logout(any());
    }
}
