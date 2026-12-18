package com.odeysys.admin.quote;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.quote.controller.MyQuotesController;
import com.odeysys.admin.quote.dto.MyQuote;
import com.odeysys.admin.quote.dto.MyQuotesRequest;
import com.odeysys.admin.quote.dto.RejectQuoteRequest;
import com.odeysys.admin.quote.service.MyQuotesService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the My Quotes page of the frontend sends them. */
@WebMvcTest(controllers = MyQuotesController.class, properties = {
        "odeysys.web.allowed-origins=https://admin.example",
        "odeysys.web.correlation-header=X-Correlation-Id",
        "odeysys.security.login-attempts.max-attempts=5",
        "odeysys.security.login-attempts.lock-time=30",
        "odeysys.security.login-attempts.lock-unit=MINUTES",
        "odeysys.messaging.url=http://localhost:1",
        "odeysys.messaging.client-id=test",
        "odeysys.messaging.api-key=test",
        "odeysys.messaging.accept=application/json"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class MyQuotesWebTest {

    private static final String PATH = "/Admin2/booking";
    /** The form's radio sends its default as text, and the statuses are numbers. */
    private static final String SEARCH = """
            {"branchId": 10, "agencyId": null, "quotesNo": null, "name": "Adam", "email": null, "dateType": "0",
             "quoteStatusValue": [0, 3], "fromDate": "12/01/2026", "toDate": null}""";
    private static final MyQuotesRequest REQUEST = new MyQuotesRequest(10, null, null, "Adam", null, null, 0, "12/01/2026", null,
            List.of("0", "3"));

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MyQuotesService service;

    @MockitoBean
    private UserRepository userRepository;

    private MockHttpSession loggedIn() {
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(userRepository.findById(9)).thenReturn(Optional.of(user));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, AdminSessionUser.builder().userId(9).build());
        return session;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, MockHttpSession session, String body) {
        return request.session(session).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void needsASession() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(post(PATH + "/myQuotes?size=10&page=1"), post(PATH + "/downloadMyQuotes?"),
                patch(PATH + "/rejectMyQuotesStatus/Q1"))) {
            mvc.perform(request).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.search(any(), eq(REQUEST), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(
                new MyQuote(10, 0, null, "Q1", "Adam", null, "", "a@b.com", "2026-12-17 10:20:30.0", "", null, 0, 0, "OneWay", 12.5,
                        "EGP", "FlightSearch", 7, List.of())), 1));
        mvc.perform(json(post(PATH + "/myQuotes?size=10&page=1"), session, SEARCH)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"branchId\":10,\"agencyId\":0,\"remarkStatus\":null,\"quotesNo\":\"Q1\","
                        + "\"clientName\":\"Adam\",\"companyName\":null,\"mobileNo\":\"\",\"emailId\":\"a@b.com\","
                        + "\"creationDate\":\"2026-12-17 10:20:30.0\",\"travelDate\":\"\",\"agentName\":null,\"status\":0,"
                        + "\"productType\":0,\"tripType\":\"OneWay\",\"amount\":12.5,\"currency\":\"EGP\","
                        + "\"savedFrom\":\"FlightSearch\",\"createdBy\":7,\"flightSearchResponseDto\":[]}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/myQuotes?"), session, "{}")).andExpect(status().isBadRequest());
    }

    @Test
    void downloads() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.excel(any(), eq(REQUEST))).thenReturn(new LegacyXls("Quote Report", 18));
        mvc.perform(json(post(PATH + "/downloadMyQuotes?"), session, SEARCH)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("Quote_Report.xls")));
    }

    @Test
    void rejects() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(json(patch(PATH + "/rejectMyQuotesStatus/Q1"), session, "{\"remarks\":2,\"status\":2}")).andExpect(status().isOk())
                .andExpect(content().string("true"));
        verify(service).reject(any(), eq("Q1"), eq(new RejectQuoteRequest(2, 2)));
        for (String body : List.of("{\"remarks\":7,\"status\":2}", "{\"remarks\":0,\"status\":2}", "{\"remarks\":1,\"status\":1}", "{}")) {
            mvc.perform(json(patch(PATH + "/rejectMyQuotesStatus/Q1"), session, body)).andExpect(status().isBadRequest());
        }
        doThrow(new NotFoundException("none")).when(service).reject(any(), eq("Q9"), any());
        mvc.perform(json(patch(PATH + "/rejectMyQuotesStatus/Q9"), session, "{\"remarks\":1,\"status\":2}")).andExpect(status().isNotFound());
    }
}
