package com.odeysys.admin.booking;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.booking.controller.BookingSearchController;
import com.odeysys.admin.booking.dto.BookingSearchRequest;
import com.odeysys.admin.booking.dto.BookingSearchRow;
import com.odeysys.admin.booking.service.BookingSearchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.common.bookingdetails.service.OrderLockService.LockResponse;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the search booking page of the frontend sends them. */
@WebMvcTest(controllers = BookingSearchController.class, properties = {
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
class BookingSearchWebTest {

    private static final String LOCK = "/v2/bookingDetails2/lockUnLock";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BookingSearchService service;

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
        for (MockHttpServletRequestBuilder request : List.of(post("/Booking2/search?size=10&page=1"),
                get("/Booking2/payment-statuses"), get("/Booking2/booking-statuses"), patch(LOCK))) {
            mvc.perform(request).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        BookingSearchRequest request = new BookingSearchRequest(null, 2, null, null, null, "Adam", null, null, 10, List.of(-11),
                "11/18/2026", "12/18/2026", null, null, null, null);
        when(service.search(any(), eq(request), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(List.of(
                new BookingSearchRow("O1", "Cairo", "Nile", "Adam Ali", "2026-12-10 10:20:30.0", "agent@a.com", 1, "Mona")), 1));
        mvc.perform(json(post("/Booking2/search?size=10&page=1"), session, """
                        {"paymentStatus": null, "bookingStatus": 2, "refundId": null, "paxFirstName": null, "paxLastName": null,
                         "clientName": "Adam", "clientEmail": null, "invoiceNo": null, "branchId": 10, "agencyIds": [-11],
                         "startDate": "11/18/2026", "endDate": "12/18/2026"}"""))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"orderId\":\"O1\",\"branchName\":\"Cairo\",\"agencyName\":\"Nile\","
                        + "\"clientName\":\"Adam Ali\",\"bookingDate\":\"2026-12-10 10:20:30.0\",\"bookedBy\":\"agent@a.com\","
                        + "\"lockStatus\":1,\"lockedBy\":\"Mona\",\"isLocked\":true}],\"total\":1}"));
        mvc.perform(json(post("/Booking2/search"), session, "{}")).andExpect(status().isBadRequest());
    }

    @Test
    void statusLists() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.paymentStatuses()).thenReturn(List.of(new IdName(5, "Payment Settled")));
        when(service.bookingStatuses()).thenReturn(List.of(new IdName(2, "Ticketed Document")));
        mvc.perform(get("/Booking2/payment-statuses").session(session))
                .andExpect(content().string("[{\"id\":5,\"name\":\"Payment Settled\"}]"));
        mvc.perform(get("/Booking2/booking-statuses").session(session))
                .andExpect(content().string("[{\"id\":2,\"name\":\"Ticketed Document\"}]"));
    }

    @Test
    void releasesTheLock() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.lockUnlock(any(), eq("O1"), eq(null))).thenReturn(new LockResponse("Root", null, false, 9, null, false));
        when(service.lockUnlock(any(), eq("O2"), eq("R2"))).thenThrow(new ConflictException("held"));
        mvc.perform(json(patch(LOCK), session, "{\"orderId\": \"O1\", \"bookingRefId\": null}")).andExpect(status().isOk())
                .andExpect(content().string("{\"lockedBy\":\"Root\",\"lockedTime\":null,\"canReleaseLock\":false,\"lockById\":9,"
                        + "\"lockDurationMinutes\":null,\"locked\":false}"));
        mvc.perform(json(patch(LOCK), session, "{\"orderId\": \"O2\", \"bookingRefId\": \"R2\"}")).andExpect(status().isConflict());
    }
}
