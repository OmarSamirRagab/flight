package com.odeysys.admin.topup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.EnumValueRepository.EnumValue;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.topup.controller.TopUpController;
import com.odeysys.admin.topup.dto.CheckPaymentRequest;
import com.odeysys.admin.topup.dto.PaymentStatus;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.dto.TopUpMessage;
import com.odeysys.admin.topup.dto.TopUpRow;
import com.odeysys.admin.topup.dto.TopUpSearchRequest;
import com.odeysys.admin.topup.dto.AddTopUpRequest;
import com.odeysys.admin.topup.service.AddTopUpService;
import com.odeysys.admin.topup.service.TopUpApprovalService;
import com.odeysys.admin.topup.service.TopUpPaymentCheckService;
import com.odeysys.admin.topup.service.TopUpSearchService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the top-up page of the frontend sends them. */
@WebMvcTest(controllers = TopUpController.class, properties = {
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
class TopUpWebTest {

    private static final String PATH = "/Admin2/topup";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TopUpSearchService search;

    @MockitoBean
    private TopUpApprovalService approval;

    @MockitoBean
    private AddTopUpService add;

    @MockitoBean
    private TopUpPaymentCheckService check;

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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void needsASession() throws Exception {
        mvc.perform(json(post(PATH + "/search"), "{\"status\":0}")).andExpect(status().isTemporaryRedirect());
        mvc.perform(json(post(PATH + "/downloadSearchResult"), "{\"status\":0}")).andExpect(status().isTemporaryRedirect());
        mvc.perform(json(put(PATH + "/action"), "{}")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get(PATH + "/status-list")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(search.search(any(), eq(new TopUpSearchRequest(List.of(), "01/31/2026", "01/31/2026", 0, null, null, null, "C")), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new TopUpRow("AGN20 / Cairo", "Nile/Adam", "C", "bankTransfer", "NA", null, null,
                        "R-1", "T1", "doc", new BigDecimal("100.000"), 0, "2026-01-31T10:00:00", "100", "AGN20", null)), 1));
        mvc.perform(json(post(PATH + "/search?size=10&page=1"), """
                        {"agencyCodes": [], "startDate": "01/31/2026", "endDate": "01/31/2026", "status": 0, "paymentType": null,
                         "refNo": null, "receiptNo": null, "paymentMode": "C"}""").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"customerName\":\"AGN20 / Cairo\",\"createdByAgencyStaff\":\"Nile/Adam\","
                        + "\"paymentMode\":\"C\",\"paymentType\":\"bankTransfer\",\"remarks\":\"NA\",\"approvalRemarks\":null,"
                        + "\"approvedRejectedBy\":null,\"receiptNo\":\"R-1\",\"bankRefNo\":\"T1\",\"docPath\":\"doc\",\"amount\":100.000,"
                        + "\"status\":0,\"createdDate\":\"2026-01-31T10:00:00\",\"createdBy\":\"100\",\"organizationCode\":\"AGN20\","
                        + "\"approvedRejectedDate\":null}],\"total\":1}"));
        mvc.perform(json(post(PATH + "/search"), "{}").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void downloadsAndLists() throws Exception {
        MockHttpSession session = loggedIn();
        when(search.excel(any(), any())).thenReturn(new LegacyXls("x", 10));
        mvc.perform(json(post(PATH + "/downloadSearchResult"), "{\"status\":0}").session(session)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.ms-excel"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"AgencyCreditLimit.xls\""));
        when(search.statuses()).thenReturn(List.of(new EnumValue(0, "Pending")));
        mvc.perform(get(PATH + "/status-list").session(session)).andExpect(content().string("[{\"code\":0,\"value\":\"Pending\"}]"));
        mvc.perform(get(PATH + "/payment-methods").session(session)).andExpect(content().string("[{\"code\":0,\"type\":\"bankTransfer\"},"
                + "{\"code\":1,\"type\":\"bankDeposit\"},{\"code\":2,\"type\":\"cashDeposit\"},{\"code\":3,\"type\":\"Discount\"},"
                + "{\"code\":4,\"type\":\"Refund\"},{\"code\":5,\"type\":\"Compensation\"},{\"code\":6,\"type\":\"qRCodeDeposit\"}]"));
    }

    @Test
    void adds() throws Exception {
        MockHttpSession session = loggedIn();
        when(add.add(any(), eq(new AddTopUpRequest(10L, "AGN20", 400.0, "doc-uuid", "Admin-12345", "hello", 0)), eq(session.getId())))
                .thenReturn(new TopUpMessage("Your Top up has been processed successfully and send for approval!!"));
        mvc.perform(json(post(PATH + "/"), """
                        {"branchId": 10, "agencyId": "AGN20", "amount": "400", "receiptNumber": "Admin-12345", "paymentType": 0,
                         "remarks": "hello", "docId": "doc-uuid"}""").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"message\":\"Your Top up has been processed successfully and send for approval!!\"}"));
        for (String body : List.of("{\"agencyId\":\"AGN20\",\"amount\":1,\"receiptNumber\":\"A\",\"paymentType\":0,\"docId\":\"d\"}",
                "{\"branchId\":10,\"receiptNumber\":\"A\",\"paymentType\":0,\"docId\":\"d\"}",
                "{\"branchId\":10,\"amount\":1,\"paymentType\":0,\"docId\":\"d\"}",
                "{\"branchId\":10,\"amount\":1,\"receiptNumber\":\"A\",\"docId\":\"d\"}",
                "{\"branchId\":10,\"amount\":1,\"receiptNumber\":\"A\",\"paymentType\":0}",
                "{\"branchId\":10,\"amount\":1,\"receiptNumber\":\"" + "x".repeat(21) + "\",\"paymentType\":0,\"docId\":\"d\"}")) {
            mvc.perform(json(post(PATH + "/"), body).session(session)).andExpect(status().isBadRequest());
        }
        mvc.perform(json(post(PATH + "/"), "{}")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void checksAFawryPayment() throws Exception {
        MockHttpSession session = loggedIn();
        when(check.check(any(), eq(new CheckPaymentRequest("T1", "0")))).thenReturn(new PaymentStatus("PAID", "963", null, "U==", true));
        mvc.perform(json(post(PATH + "/check-status"), """
                        {"topUpRefNumber": "T1", "paymentGatewayEnum": 0, "organizationCode": "AGN20", "createdBy": "77"}""").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"orderStatus\":\"PAID\",\"paymentRefNumber\":\"963\",\"errorMessage\":null,"
                        + "\"merchantRefNumber\":\"U==\",\"statusChanged\":true}"));
        for (String body : List.of("{}", "{\"topUpRefNumber\":\"T1\",\"paymentGatewayEnum\":1}")) {
            mvc.perform(json(post(PATH + "/check-status"), body).session(session)).andExpect(status().isBadRequest());
        }
        mvc.perform(json(post(PATH + "/check-status"), "{}")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void decides() throws Exception {
        MockHttpSession session = loggedIn();
        when(approval.decide(any(), eq(new TopUpActionRequest("T1", "ok", 1)))).thenReturn(new TopUpMessage("Top Up Approved"));
        when(approval.decide(any(), eq(new TopUpActionRequest("T1", "no", 2)))).thenThrow(new ConflictException("decided"));
        mvc.perform(json(put(PATH + "/action"), "{\"refNo\":\"T1\",\"remark\":\"ok\",\"status\":1}").session(session))
                .andExpect(status().isOk()).andExpect(content().string("{\"message\":\"Top Up Approved\"}"));
        mvc.perform(json(put(PATH + "/action"), "{\"refNo\":\"T1\",\"remark\":\"no\",\"status\":2}").session(session))
                .andExpect(status().isConflict());
        for (String body : List.of("{\"remark\":\"\",\"status\":1}", "{\"refNo\":\"T1\",\"status\":1}",
                "{\"refNo\":\"T1\",\"remark\":\"\"}", "{\"refNo\":\"T1\",\"remark\":\"\",\"status\":3}")) {
            mvc.perform(json(put(PATH + "/action"), body).session(session)).andExpect(status().isBadRequest());
        }
    }
}
