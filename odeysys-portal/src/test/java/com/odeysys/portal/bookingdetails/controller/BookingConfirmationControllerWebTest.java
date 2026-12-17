package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.service.BookingConfirmationService;
import com.odeysys.common.bookingdetails.service.BookingConfirmationService.Viewer;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BookingConfirmationController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class BookingConfirmationControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BookingConfirmationService service;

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
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).agencyCode("AGN1")
                .agentId("40").branchId("3").countryId("65").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void bothPagesKeepDotsInTheOrderId() throws Exception {
        mvc.perform(get("/v2/viewETicket/ORD.1").session(session)).andExpect(status().isOk());
        mvc.perform(get("/v2/bookingConfirm/ORD.1").session(session)).andExpect(status().isOk());

        Viewer viewer = new Viewer("AGN1", null, "40", "3", "65", null, null, 0, 0);
        verify(service).load("ORD.1", viewer, true);
        verify(service).load("ORD.1", viewer, false);
    }

    @Test
    void anotherAgencysOrderIsRefused() throws Exception {
        when(service.load(eq("ORD1"), any(), eq(true))).thenThrow(LegacyErrorModelException.unauthorized());

        mvc.perform(get("/v2/viewETicket/ORD1").session(session)).andExpect(status().isUnauthorized())
                .andExpect(content().json("""
                        {"errorCode":401,"message":"Error! This user is not authorized"}"""));
    }
}
