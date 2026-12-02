package com.odeysys.portal.auth;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.otp.OtpService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.controller.OtpController;
import com.odeysys.portal.auth.service.AgentLoginService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OtpController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class OtpControllerWebTest {

    private static final String VERIFY_BODY = "{\"userID\":7,\"otp\":\"123456\",\"userDeviceFingerPrint\":\"fp\","
            + "\"signature\":\"sig\",\"otpChannel\":3}";
    private static final String SEND_BODY = "{\"userID\":7,\"userDeviceFingerPrint\":\"fp\",\"signature\":\"sig\","
            + "\"otpChannel\":3}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OtpService otpService;

    @MockitoBean
    private AgentLoginService loginService;

    @MockitoBean
    private UserRepository userRepository;

    private static MockHttpSession pendingSession(int userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.OTP_PENDING_USER_ID, userId);
        return session;
    }

    @Test
    void verifyWithoutPasswordStepIsRefused() throws Exception {
        mvc.perform(post("/v2/auth/otp/verify").contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("ERROR 1401: Invalid credentials"));
        verify(otpService, never()).verify(anyInt(), anyString(), anyString());
    }

    @Test
    void verifyForAnotherUserThanThePendingOneIsRefused() throws Exception {
        mvc.perform(post("/v2/auth/otp/verify").session(pendingSession(8))
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isBadRequest());
    }

    @Test
    void successfulVerifyLogsInWithEmptyBody() throws Exception {
        when(otpService.verify(7, "123456", "fp")).thenReturn(new OtpService.VerifyResult(true, false, false));

        mvc.perform(post("/v2/auth/otp/verify").session(pendingSession(7))
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
        verify(loginService).completeOtpLogin(any(Integer.class), any());
    }

    @Test
    void failedVerifyReturnsLegacyStateWithoutTheCode() throws Exception {
        when(otpService.verify(7, "123456", "fp")).thenReturn(new OtpService.VerifyResult(false, true, true));
        when(otpService.otpLength()).thenReturn(6);

        mvc.perform(post("/v2/auth/otp/verify").session(pendingSession(7))
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"userID\":7,\"otp\":null,\"userDeviceFingerPrint\":\"fp\","
                        + "\"isLocked\":true,\"isExceededResend\":true,\"otpLength\":6,\"signature\":\"sig\","
                        + "\"otpChannel\":3}"));
    }

    @Test
    void sendErrorMessageIsLegacy400() throws Exception {
        when(otpService.send(7, "sig", 3)).thenReturn("ERROR 1403: Invalid Email");

        mvc.perform(post("/v2/auth/otp/send").session(pendingSession(7))
                        .contentType(MediaType.APPLICATION_JSON).content(SEND_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("ERROR 1403: Invalid Email"));
    }

    @Test
    void sendSuccessEchoesRequestWithOtpLength() throws Exception {
        when(otpService.send(7, "sig", 3)).thenReturn("OTP sent successfully.");
        when(otpService.otpLength()).thenReturn(6);

        mvc.perform(post("/v2/auth/otp/send").session(pendingSession(7))
                        .contentType(MediaType.APPLICATION_JSON).content(SEND_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isLocked").value(false))
                .andExpect(jsonPath("$.otpLength").value(6))
                .andExpect(jsonPath("$.otpChannel").value(3));
    }

    @Test
    void failedResendDeliveryIs400WithBody() throws Exception {
        when(otpService.resend(7, 3)).thenReturn(new OtpService.ResendResult(false, false, false));

        mvc.perform(post("/v2/auth/otp/resend").session(pendingSession(7))
                        .contentType(MediaType.APPLICATION_JSON).content(SEND_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.isLocked").value(false))
                .andExpect(jsonPath("$.isExceededResend").value(false));
    }
}
