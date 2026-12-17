package com.odeysys.admin.auth.controller;

import com.odeysys.admin.auth.dto.MessageResponse;
import com.odeysys.admin.auth.dto.ResetLinkResponse;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.auth.service.AdminPasswordService;
import com.odeysys.admin.auth.service.AdminPasswordService.ResetRefusedException;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.security.password.PasswordSettings;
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

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AdminPasswordController.class, PasswordSettingsController.class}, properties = {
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
class AdminPasswordControllerWebTest {

    private static final String CHANGE_BODY =
            "{\"userId\":\"9\",\"oldPassword\":\"a\",\"newPassword\":\"b\",\"confirmPassword\":\"b\"}";
    private static final String RESET_BODY =
            "{\"userEncId\":\"OQ==\",\"token\":\"t\",\"newPassword\":\"b\",\"confNewPassword\":\"b\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AdminPasswordService passwordService;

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
    void changePasswordWithTheLegacyTrailingSlashNeedsASession() throws Exception {
        mvc.perform(post("/Admin2/changePassword/").contentType(MediaType.APPLICATION_JSON).content(CHANGE_BODY))
                .andExpect(status().isTemporaryRedirect());

        when(passwordService.changePassword(any(), any(), any()))
                .thenReturn(new MessageResponse("Password changed successfully"));
        mvc.perform(post("/Admin2/changePassword/").session(loggedIn())
                        .contentType(MediaType.APPLICATION_JSON).content(CHANGE_BODY))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"message\":\"Password changed successfully\"}", true));
    }

    @Test
    void refusedChangeIs400WithTheMessage() throws Exception {
        when(passwordService.changePassword(any(), any(), any()))
                .thenThrow(new BadRequestException("Password change was not successful: Please try again"));
        mvc.perform(post("/Admin2/changePassword/").session(loggedIn())
                        .contentType(MediaType.APPLICATION_JSON).content(CHANGE_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password change was not successful: Please try again"));
    }

    @Test
    void recoveryEndpointsArePublic() throws Exception {
        mvc.perform(get("/Admin2/checkCredentials").param("userName", "ann"))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
        verify(passwordService).sendResetLink("ann");

        when(passwordService.checkLink(any())).thenReturn(ResetLinkResponse.failed("Link is not valid."));
        mvc.perform(post("/Admin2/resetPassword").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"token\":null,\"userId\":null,\"message\":\"Link is not valid.\"}", true));
    }

    @Test
    void wrongUserNameIs400() throws Exception {
        doThrow(new BadRequestException("Wrong Details, please re-enter to continue."))
                .when(passwordService).sendResetLink("x");
        mvc.perform(get("/Admin2/checkCredentials").param("userName", "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Wrong Details, please re-enter to continue."));
    }

    @Test
    void refusedResetIsAPlainMessageBody() throws Exception {
        when(passwordService.resetPassword(any())).thenThrow(new ResetRefusedException("Error"));
        mvc.perform(post("/Admin2/resetPasswordDetails").contentType(MediaType.APPLICATION_JSON).content(RESET_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"Error\"}", true));
    }

    @Test
    void resetWithoutConfirmationIsRejectedBeforeTheService() throws Exception {
        mvc.perform(post("/Admin2/resetPasswordDetails").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userEncId\":\"OQ==\",\"newPassword\":\"b\"}"))
                .andExpect(status().isBadRequest());
        verify(passwordService, never()).resetPassword(any());
    }

    @Test
    void expiredPasswordIsPublic() throws Exception {
        when(passwordService.changeExpiredPassword(any(), any()))
                .thenReturn(new MessageResponse("Password changed successfully"));
        mvc.perform(post("/Admin2/expirePassword").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"b\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void passwordSettingsArePublic() throws Exception {
        when(passwordService.settings()).thenReturn(new PasswordSettings(8, 15));
        mvc.perform(get("/settings/password"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"minLength\":8,\"maxLength\":15}", true));
    }
}
