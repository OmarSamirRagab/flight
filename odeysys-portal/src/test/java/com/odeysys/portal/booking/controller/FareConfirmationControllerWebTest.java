package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.service.FareConfirmationPortalService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = FareConfirmationController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class FareConfirmationControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private FareConfirmationPortalService service;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(user.getLastModifiedPassTime()).thenReturn(PASSWORD_CHANGED);
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER,
                PortalSessionUser.builder().userId(7).agencyCode("AGN1").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void notAvailableAnswersTheLegacyConflictBody() throws Exception {
        when(service.confirm(any(), any())).thenThrow(new LegacyErrorModelException(409,
                "Sorry, the selected flight is no longer available for booking.", "FC-001"));

        mvc.perform(post("/v2/booking/fare-confirmation").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offers\":{\"OFF\":{\"priceDetails\":{\"onFlyMarkupAmount\":{\"amount\":5,"
                                + "\"currency\":\"EGP\"},\"totalOfferAmount\":{\"amount\":1}},\"journeyReferenceIds\":[]}},"
                                + "\"journeys\":{},\"tripType\":\"OneWay\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"errorCode\":409,\"typeCode\":\"FC-001\","
                        + "\"message\":\"Sorry, the selected flight is no longer available for booking.\","
                        + "\"technical\":null}", true));
    }

    @Test
    void deleteOfferAnswersNoContent() throws Exception {
        mvc.perform(delete("/v2/booking/offer").session(session).header("FlightToken", "tok"))
                .andExpect(status().isNoContent());
        verify(service).release(any(), eq("tok"));
    }

    @Test
    void deleteWithoutTokenIsABadRequest() throws Exception {
        doThrow(LegacyApiException.badRequest("Flight token is required")).when(service).release(any(), isNull());
        mvc.perform(delete("/v2/booking/offer").session(session))
                .andExpect(status().isBadRequest());
    }
}
