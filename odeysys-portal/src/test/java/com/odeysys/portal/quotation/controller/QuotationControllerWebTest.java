package com.odeysys.portal.quotation.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.dto.QuotePassenger;
import com.odeysys.portal.quotation.service.QuotationPassengerService;
import com.odeysys.portal.quotation.service.QuotationPaxService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = QuotationController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class QuotationControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private QuotationPaxService paxService;

    @MockitoBean
    private QuotationPassengerService passengerService;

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
    void passengersInLegacyPaxDtoOrder() throws Exception {
        when(paxService.allPassengers(any(), eq("ahm"))).thenReturn(List.of(
                new QuotationPax("Ahmed", null, List.of("a@x.com"), "+20-100", "60", false)));

        mvc.perform(get("/v2/quotation/get-all-passengers").param("keyword", "ahm").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("[{\"firstName\":\"Ahmed\",\"lastName\":null,\"email\":[\"a@x.com\"],"
                        + "\"phone\":\"+20-100\",\"nationality\":\"60\",\"newUser\":false}]"));
    }

    @Test
    void shortKeywordIsExcDto() throws Exception {
        when(paxService.allPassengers(any(), eq("ab")))
                .thenThrow(LegacyApiException.badRequest("Name must be a minimum of 3 characters."));

        mvc.perform(get("/v2/quotation/get-all-passengers").param("keyword", "ab").session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("Name must be a minimum of 3 characters."));
    }

    @Test
    void validateAnswersABareBoolean() throws Exception {
        when(paxService.validate(any(), eq(new QuotationPax("A", "B", List.of("a@x.com"), "+20-1", null, true))))
                .thenReturn(true);

        mvc.perform(post("/v2/quotation/validate-passenger").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"A\",\"lastName\":\"B\",\"email\":[\"a@x.com\"],\"phone\":\"+20-1\","
                                + "\"newUser\":true}"))
                .andExpect(status().isOk())
                .andExpect(content().string("true"));
    }

    @Test
    void quotePassengersInLegacyPassengerShape() throws Exception {
        QuotePassenger.ServiceQuoteData data = QuotationPassengerServiceShape.empty();
        when(passengerService.passengers(any(), eq("TOK"), eq("Q1"))).thenReturn(List.of(new QuotePassenger(1, 1, 0,
                null, new QuotePassenger.Name("John", "Doe"), true, new java.util.Date(0), "j@x.com",
                new QuotePassenger.Phone(100, "+20"), new QuotePassenger.Document(1, null, null), "EG", "5", null,
                null, null, new QuotePassenger.ServiceQuote(data, "EGP"))));

        mvc.perform(get("/v2/quotation/Q1").session(session).header("FlightToken", "TOK"))
                .andExpect(status().isOk())
                .andExpect(content().string("[{\"sequence\":1,\"passengerType\":1,\"title\":0,\"assignedTo\":null,"
                        + "\"name\":{\"firstName\":\"John\",\"lastName\":\"Doe\"},\"leadPassenger\":true,\"dob\":0,"
                        + "\"email\":\"j@x.com\",\"phone\":{\"number\":100,\"code\":\"+20\"},"
                        + "\"document\":{\"type\":1,\"id\":null,\"expirationDate\":null},\"nationality\":\"EG\","
                        + "\"selectedPassengerId\":\"5\",\"ticketNumber\":null,\"frequentFlyer\":null,"
                        + "\"passengerRefID\":null,\"flightServiceQuote\":{\"flightServiceQuote\":{"
                        + "\"ancillaries\":{\"onwardRoutes\":[],\"returnRoutes\":[]},"
                        + "\"baggage\":{\"onwardJourney\":{\"options\":[]},\"returnJourney\":{\"options\":[]}},"
                        + "\"bundles\":{\"onwardJourney\":[],\"returnJourney\":[]},"
                        + "\"onwardSelectedSeats\":null,\"returnSelectedSeats\":null},\"currency\":\"EGP\"}}]"));
    }

    private static final class QuotationPassengerServiceShape {
        static QuotePassenger.ServiceQuoteData empty() {
            return new QuotePassenger.ServiceQuoteData(
                    new QuotePassenger.Ancillaries(List.of(), List.of()),
                    new QuotePassenger.Baggage(new QuotePassenger.BaggageDirection(List.of()),
                            new QuotePassenger.BaggageDirection(List.of())),
                    new QuotePassenger.Bundles(List.of(), List.of()), null, null);
        }
    }
}
