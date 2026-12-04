package com.odeysys.portal.booking.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.AddPaxRequest;
import com.odeysys.portal.booking.dto.AddPaxResponse;
import com.odeysys.portal.booking.service.AddPaxPortalService;
import com.odeysys.portal.booking.service.PassengerDetailsPortalService;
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

@WebMvcTest(controllers = PassengerDetailsController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class AddPaxControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final String BODY = """
            {"passengers":[{"sequence":1,"passengerType":1,"title":0,"name":{"firstName":"John","lastName":"Doe"},
            "leadPassenger":true,"dob":"1990-05-01","email":"j@x.com","phone":{"code":"20","number":1001234567},
            "document":{"type":1,"id":"A1","expirationDate":""},"nationality":"EG","selectedPassengerId":null,
            "assignedTo":null,"frequentFlyer":null,"ticketNumber":null,
            "flightServiceQuote":{"currency":"EGP","flightServiceQuote":{"bundles":{"onwardJourney":[]}}}}]}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PassengerDetailsPortalService service;

    @MockitoBean
    private AddPaxPortalService addPaxService;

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
    void readsTheFrontendBodyAndAnswersTheOfferIdentity() throws Exception {
        when(addPaxService.addPax(any(), eq("TOK"), any())).thenReturn(new AddPaxResponse("OFF-P", "resp-P"));

        mvc.perform(post("/v2/booking/add-pax").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"addPassengerDetailsOfferId\":\"OFF-P\",\"responseId\":\"resp-P\"}"));

        ArgumentCaptor<AddPaxRequest> request = ArgumentCaptor.forClass(AddPaxRequest.class);
        verify(addPaxService).addPax(any(), eq("TOK"), request.capture());
        var passenger = request.getValue().passengers().getFirst();
        assertThat(passenger.phone().number()).isEqualTo("1001234567");
        assertThat(passenger.document().expirationDate()).isEmpty();
        assertThat(passenger.name().firstName()).isEqualTo("John");
    }

    @Test
    void missingDocumentsAnswerTheApiError() throws Exception {
        when(addPaxService.addPax(any(), any(), any())).thenThrow(new ValidationException(
                "Travel document details are required for all passengers on international flights")
                .addDetails(List.of(ErrorDetail.of("passengers[0].document.expirationDate",
                        "DOCUMENT_EXPIRATION_DATE_REQUIRED", "Travel document expiration date is required"))));

        mvc.perform(post("/v2/booking/add-pax").session(session).header("FlightToken", "TOK")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is(422))
                .andExpect(content().json("""
                        {"status":422,"message":"Travel document details are required for all passengers on international flights",
                         "details":[{"field":"passengers[0].document.expirationDate","code":"DOCUMENT_EXPIRATION_DATE_REQUIRED",
                         "message":"Travel document expiration date is required"}]}"""));
    }
}
