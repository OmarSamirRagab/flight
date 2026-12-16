package com.odeysys.portal.quote.controller;

import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.quote.dto.MyQuote;
import com.odeysys.portal.quote.service.MyQuotesService;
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

@WebMvcTest(controllers = MyQuotesController.class, properties = {
        "odeysys.web.allowed-origins=https://portal.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class MyQuotesControllerWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MyQuotesService service;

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
    void pageOfQuotesInLegacyOrder() throws Exception {
        when(service.search(any(), any(), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(new MyQuote("Q1",
                null, "John", null, "", "j@x.com", "2026-08-05 13:59:18.0", "", "Agency", 0, 0, "OneWay", 100.5,
                "EGP", "FlightSearch", 7, List.of())), 3));

        mvc.perform(post("/v2/booking/myQuotes").param("page", "1").param("size", "10").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quoteStatusValue\":[\"-1\"],\"dateType\":0}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"quotesNo\":\"Q1\",\"remarkStatus\":null,\"clientName\":\"John\","
                        + "\"companyName\":null,\"mobileNo\":\"\",\"emailId\":\"j@x.com\","
                        + "\"creationDate\":\"2026-08-05 13:59:18.0\",\"travelDate\":\"\",\"agentName\":\"Agency\","
                        + "\"status\":0,\"productType\":0,\"tripType\":\"OneWay\",\"amount\":100.5,"
                        + "\"currency\":\"EGP\",\"savedFrom\":\"FlightSearch\",\"createdBy\":7,"
                        + "\"flightSearchResponseDto\":[]}],\"total\":3}"));
    }
}
