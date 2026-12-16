package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndHoldRequest;
import com.odeysys.portal.booking.dto.BookAndHoldResponse;
import com.odeysys.portal.booking.service.HoldBookingPortalService;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = HoldBookingController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class HoldBookingControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final String BODY = """
            {"passengers":[{"sequence":1,"passengerType":1,"title":0,"name":{"firstName":"John","lastName":"Doe"},
            "leadPassenger":true,"dob":"1990-05-01","email":"j@x.com","phone":{"code":"20","number":1001234567},
            "document":{"type":1,"id":"A1","expirationDate":""},"nationality":"EG","selectedPassengerId":null,
            "assignedTo":null,"frequentFlyer":null,"ticketNumber":null,
            "flightServiceQuote":{"currency":"EGP","flightServiceQuote":{"bundles":{"onwardJourney":[]}}}}],
            "sendBookingConfirmationEmail":true}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private HoldBookingPortalService holdService;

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
    void readsTheFrontendBodyAndAnswersTheOrder() throws Exception {
        when(holdService.hold(any(), eq("TOK"), any())).thenReturn(new BookAndHoldResponse("ORD1", "ODY-BR-F1"));

        mvc.perform(post("/v2/booking/save-book-and-hold").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderId\":\"ORD1\",\"bookingRef\":\"ODY-BR-F1\"}"));

        ArgumentCaptor<BookAndHoldRequest> request = ArgumentCaptor.forClass(BookAndHoldRequest.class);
        verify(holdService).hold(any(), eq("TOK"), request.capture());
        assertThat(request.getValue().sendBookingConfirmationEmail()).isTrue();
        assertThat(request.getValue().passengers().getFirst().name().lastName()).isEqualTo("Doe");
    }

    @Test
    void aFailedHoldAnswers409WithTheOrderAtTopLevelForTheFrontendAndInData() throws Exception {
        when(holdService.hold(any(), any(), any())).thenThrow(
                new BookingFailedException("Booking Has been failed!", "ORD1", "ODY-BR-F1"));

        mvc.perform(post("/v2/booking/save-book-and-hold").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(content().json("""
                        {"status":409,"error":"CONFLICT","message":"Booking Has been failed!",
                         "orderId":"ORD1","bookingRef":"ODY-BR-F1",
                         "data":{"orderId":"ORD1","bookingRef":"ODY-BR-F1"}}"""));
    }
}
