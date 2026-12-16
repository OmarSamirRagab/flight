package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.RefundMoney;
import com.odeysys.common.bookingdetails.dto.VoidTicketResponse;
import com.odeysys.common.bookingdetails.service.RefundAccess.Agent;
import com.odeysys.common.bookingdetails.service.VoidTicketService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = VoidRequestController.class, properties = {
        "odeysys.portal.void-request.enabled=true",
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class VoidRequestControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private VoidTicketService voids;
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
                .userAlias("omar").agencyCode("AGN1").countryId("60").products(List.of()).build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void answersInTheLegacyShape() throws Exception {
        when(voids.voidTickets(eq(5), eq(List.of(1, 2)), any())).thenReturn(new VoidTicketResponse(200, "Voided",
                new VoidTicketResponse.Payload(6, new RefundMoney(60, "AED"), new RefundMoney(1740.5, "AED"))));
        perform("{\"flightId\":5,\"passengerNos\":[1,2]}").andExpect(status().isOk())
                .andExpect(content().string("{\"statusCode\":200,\"message\":\"Voided\",\"payload\":{\"requestStatus\":6,"
                        + "\"voidCharge\":{\"amount\":60.0,\"currency\":\"AED\"},"
                        + "\"creditAmount\":{\"amount\":1740.5,\"currency\":\"AED\"}}}"));
        ArgumentCaptor<Agent> agent = ArgumentCaptor.forClass(Agent.class);
        verify(voids).voidTickets(anyInt(), any(), agent.capture());
        assertThat(agent.getValue().userId()).isEqualTo(7);
        assertThat(agent.getValue().agencyCode()).isEqualTo("AGN1");
        assertThat(agent.getValue().correlationId()).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"passengerNos\":[1]}", "{\"flightId\":5}", "{\"flightId\":5,\"passengerNos\":[]}",
            "{\"flightId\":5,\"passengerNos\":[null]}", "{\"flightId\":5,\"passengerNos\":[1.5]}",
            "{\"flightId\":\"5\",\"passengerNos\":[1]}", "{"})
    void refusesAnIncompleteRequest(String body) throws Exception {
        perform(body).andExpect(status().is4xxClientError()).andExpect(jsonPath("$.message").isNotEmpty());
        verifyNoInteractions(voids);
    }

    @Test
    void errors() throws Exception {
        when(voids.voidTickets(anyInt(), any(), any())).thenThrow(new ConflictException("Void is not available"));
        perform("{\"flightId\":5,\"passengerNos\":[1]}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Void is not available"));
        org.mockito.Mockito.doThrow(new InternalServerException("secret")).when(voids).voidTickets(eq(6), any(), any());
        perform("{\"flightId\":6,\"passengerNos\":[1]}").andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
        mvc.perform(post("/v2/bookingDetails2/void-request").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is3xxRedirection());
        verify(voids, org.mockito.Mockito.times(2)).voidTickets(anyInt(), any(), any());
    }

    private ResultActions perform(String body) throws Exception {
        return mvc.perform(post("/v2/bookingDetails2/void-request").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
