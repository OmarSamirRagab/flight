package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.service.OrderLockService;
import com.odeysys.common.bookingdetails.service.OrderNotesService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OrderWorkflowController.class, properties = {
        "odeysys.portal.booking-details.enabled=true",
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class OrderWorkflowControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private OrderNotesService notes;
    @MockitoBean
    private OrderLockService locks;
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
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).agentType(3)
                .agencyCode("AGN1").countryId("60").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void addNotesAnswersLikeLegacy() throws Exception {
        when(notes.add(eq(9), eq(List.of("R1")), eq(10), eq("x"), any())).thenReturn(Optional.empty());
        mvc.perform(post("/v2/bookingDetails2/add-notes").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bookingReferenceNo":["R1"],"operationType":10,"contentId":9,"noteText":"x"}"""))
                .andExpect(status().isOk())
                .andExpect(content().string("""
                        {"message":"Note Added Successfully..!!!","statusCode":200,"error":false}"""));

        when(notes.add(any(), any(), any(), any(), any())).thenReturn(Optional.of("too late"));
        mvc.perform(post("/v2/bookingDetails2/add-notes").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bookingReferenceNo":"R1","operationType":10,"contentId":9,"noteText":"x"}"""))
                .andExpect(status().isConflict())
                .andExpect(content().string("{\"message\":\"too late\",\"statusCode\":409,\"error\":true}"));
    }

    @Test
    void lockAnswersLikeLegacy() throws Exception {
        when(locks.toggle("O1", null, 7, "AGN1"))
                .thenReturn(new OrderLockService.LockResponse("Mona", null, true, 7, 5, true));
        String body = "{\"bookingRefId\":null,\"orderId\":\"O1\"}";
        mvc.perform(patch("/v2/bookingDetails2/lockUnLock").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"lockedBy\":\"Mona\",\"lockedTime\":null,\"canReleaseLock\":true,"
                        + "\"lockById\":7,\"lockDurationMinutes\":5,\"locked\":true}"));

        when(locks.toggle("O1", null, 7, "AGN1")).thenThrow(new ConflictException("held"));
        mvc.perform(patch("/v2/bookingDetails2/lockUnLock").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("held"));
    }

    @Test
    void withdrawWithoutNotesIsABadRequest() throws Exception {
        mvc.perform(patch("/v2/bookingDetails2/update-notes-status").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingReferenceNo\":\"R1\",\"contentId\":9,\"noteId\":1}"))
                .andExpect(status().isBadRequest()).andExpect(content().string(""));
    }
}
