package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.service.FareRecheckService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareRecheckRequest;
import com.odeysys.portal.booking.dto.FareRecheckResponse;
import com.odeysys.portal.booking.service.FareRecheckPortalService;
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

import java.math.BigDecimal;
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

@WebMvcTest(controllers = FareRecheckController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class FareRecheckControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final String BODY = """
            {"passengers":[{"sequence":1,"passengerType":1,"title":0,"name":{"firstName":"John","lastName":"Doe"},
            "leadPassenger":true,"dob":"1990-05-01","email":"j@x.com","phone":{"code":"20","number":1001234567},
            "document":{"type":1,"id":"A1","expirationDate":""},"nationality":"EG",
            "flightServiceQuote":{"currency":"EGP","flightServiceQuote":{"bundles":{"onwardJourney":[]}}}}]}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private FareRecheckPortalService service;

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
    void bookAnswersTheLegacyBodyWithoutTheFlightWhenEqual() throws Exception {
        Money price = new Money(new BigDecimal("106.00"), "EGP");
        when(service.recheck(any(), eq("TOK"), any(), eq(FareRecheckService.Mode.BOOK)))
                .thenReturn(new FareRecheckResponse(price, price, 2, null, null));

        mvc.perform(post("/v2/booking/fare-recheck-book").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"oldPrice\":{\"amount\":106.00,\"currency\":\"EGP\"},"
                        + "\"currentPrice\":{\"amount\":106.00,\"currency\":\"EGP\"},\"fareStatus\":2}"));

        ArgumentCaptor<FareRecheckRequest> request = ArgumentCaptor.forClass(FareRecheckRequest.class);
        verify(service).recheck(any(), eq("TOK"), request.capture(), eq(FareRecheckService.Mode.BOOK));
        assertThat(request.getValue().passengers().getFirst().name().firstName()).isEqualTo("John");
    }

    @Test
    void holdUsesTheHoldModeAndAGoneFlightAnswers410() throws Exception {
        when(service.recheck(any(), eq("TOK"), any(), eq(FareRecheckService.Mode.HOLD)))
                .thenThrow(new LegacyErrorModelException(410,
                        "Sorry, the selected flight is no longer available for booking."));

        mvc.perform(post("/v2/booking/fare-recheck-hold").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is(410));
    }

    @Test
    void withoutASessionSecurityAnswersAndTheServiceIsNotCalled() throws Exception {
        mvc.perform(post("/v2/booking/fare-recheck-book").header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is(307));
        org.mockito.Mockito.verifyNoInteractions(service);
    }
}
