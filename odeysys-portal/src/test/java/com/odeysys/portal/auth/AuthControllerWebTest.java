package com.odeysys.portal.auth;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.PasswordExpiredException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.entity.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.controller.AuthController;
import com.odeysys.portal.auth.dto.LoginResponse;
import com.odeysys.portal.auth.service.AgentLoginService;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Wire contract of the auth endpoints and of the security layer, as the existing frontend sees it. */
@WebMvcTest(controllers = AuthController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class AuthControllerWebTest {

    private static final String LOGIN_BODY =
            "{\"email\":\"a@b.c\",\"password\":\"secret\",\"agencyCode\":\"AG1\",\"remember\":false}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AgentLoginService loginService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private com.odeysys.portal.auth.password.ForgotPasswordService forgotPasswordService;

    @MockitoBean
    private com.odeysys.portal.auth.password.PasswordChangeService passwordChangeService;

    @MockitoBean
    private com.odeysys.portal.registration.RegistrationService registrationService;

    @Test
    void successfulLoginReturnsLegacyJsonInLegacyOrder() throws Exception {
        when(loginService.login(any(), any())).thenReturn(LoginResponse.loggedIn("S1"));

        mvc.perform(post("/v2/auth/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        "{\"viewForm\":\"redirect:/dashboard/dashboardHome\",\"otpLength\":0,\"sessionId\":\"S1\"}"));
    }

    @Test
    void businessFailureUsesLegacyExcDto() throws Exception {
        when(loginService.login(any(), any()))
                .thenThrow(LegacyApiException.badRequest("Invalid credentials, Please try again."));

        mvc.perform(post("/v2/auth/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("Invalid credentials, Please try again."))
                .andExpect(jsonPath("$.requestId").isString())
                .andExpect(jsonPath("$.errorMessages").doesNotExist());
    }

    @Test
    void expiredPasswordIsPlainText403() throws Exception {
        when(loginService.login(any(), any())).thenThrow(
                new PasswordExpiredException("Your password is expired, Please change your password to login"));

        mvc.perform(post("/v2/auth/loginAction").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().string("Your password is expired, Please change your password to login"));
    }

    @Test
    void missingFieldsUseApiErrorWithDetails() throws Exception {
        mvc.perform(post("/v2/auth/loginAction").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"password\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request validation failed"))
                .andExpect(jsonPath("$.path").value("/v2/auth/loginAction"))
                .andExpect(jsonPath("$.details[?(@.field=='email')]").exists())
                .andExpect(jsonPath("$.details[?(@.field=='agencyCode')]").exists());
    }

    @Test
    void protectedPathWithoutSessionIsLegacy307() throws Exception {
        mvc.perform(get("/v2/dashboard/anything"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(content().string("{\"errorCode\":307,\"typeCode\":null,"
                        + "\"message\":\"Session has been expired. Please login again\",\"technical\":null}"));
    }

    @Test
    void validSessionPassesSecurity() throws Exception {
        LocalDateTime passwordChanged = LocalDateTime.of(2026, 1, 1, 10, 0);
        mockUser(7, true, passwordChanged);

        mvc.perform(get("/v2/dashboard/anything").session(sessionFor(7, passwordChanged)))
                // Authenticated: reaches MVC, which has no such endpoint yet.
                .andExpect(status().isNotFound());
    }

    @Test
    void passwordChangedSinceLoginEndsSession() throws Exception {
        mockUser(7, true, LocalDateTime.of(2026, 2, 1, 10, 0));

        mvc.perform(get("/v2/dashboard/anything").session(sessionFor(7, LocalDateTime.of(2026, 1, 1, 10, 0))))
                .andExpect(status().isTemporaryRedirect());
    }

    @Test
    void deactivatedUserEndsSession() throws Exception {
        LocalDateTime passwordChanged = LocalDateTime.of(2026, 1, 1, 10, 0);
        mockUser(7, false, passwordChanged);

        mvc.perform(get("/v2/dashboard/anything").session(sessionFor(7, passwordChanged)))
                .andExpect(status().isTemporaryRedirect());
    }

    @Test
    void corsPreflightFromAllowedOriginAllowsCredentials() throws Exception {
        mvc.perform(options("/v2/auth/loginAction")
                        .header("Origin", "https://portal.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://portal.example"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void corsPreflightFromUnknownOriginIsRejected() throws Exception {
        mvc.perform(options("/v2/auth/loginAction")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    private void mockUser(int userId, boolean active, LocalDateTime passwordChanged) {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(active);
        when(user.getLastModifiedPassTime()).thenReturn(passwordChanged);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
    }

    private static MockHttpSession sessionFor(int userId, LocalDateTime passwordChangedAtLogin) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER,
                PortalSessionUser.builder().userId(userId).products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, passwordChangedAtLogin);
        return session;
    }
}
