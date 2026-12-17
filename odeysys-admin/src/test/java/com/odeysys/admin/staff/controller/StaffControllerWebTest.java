package com.odeysys.admin.staff.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.staff.dto.StaffDetails;
import com.odeysys.admin.staff.dto.StaffRequest;
import com.odeysys.admin.staff.dto.StaffRow;
import com.odeysys.admin.staff.service.StaffService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = StaffController.class, properties = {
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
class StaffControllerWebTest {

    /** As the add-staff page sends it. */
    private static final String STAFF = """
            {"userType":4,"operatingCountryIds":[5],"branchIds":[11],"departmentIds":[21],"employeeName":"Mona",
             "employeeEmail":"mona@example.com","employeePhone":"+20-1000000000","secondaryPhoneNumber":null,
             "userName":"mona","approverList":-1,"importPnrOption":false,"isUndercut":false,"roleIds":[31]}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StaffService staffService;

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
        mvc.perform(json(post("/Admin2/Staff/"), STAFF)).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/Admin2/Staff/5")).andExpect(status().isTemporaryRedirect());
        verifyNoInteractions(staffService);
    }

    @Test
    void createWithTheTrailingSlashOfTheFrontend() throws Exception {
        mvc.perform(json(post("/Admin2/Staff/"), STAFF).session(loggedIn()))
                .andExpect(status().isCreated()).andExpect(content().string(""));
        ArgumentCaptor<StaffRequest> request = ArgumentCaptor.forClass(StaffRequest.class);
        verify(staffService).create(any(), request.capture());
        assertThat(request.getValue().isUndercut()).isFalse();
        assertThat(request.getValue().roleIds()).containsExactly(31);
    }

    @Test
    void otherWritesAnswerWithoutABody() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(json(put("/Admin2/Staff/5"), STAFF).session(session))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        mvc.perform(json(put("/Admin2/Staff/approve-reject/5"), "{\"approvalStatus\":2,\"remarks\":\"no\"}").session(session))
                .andExpect(status().isNoContent());
        mvc.perform(json(put("/Admin2/Staff/enable-disable/5"), "{\"status\":0}").session(session))
                .andExpect(status().isNoContent());
        verify(staffService).changeStatus(any(), eq(5), eq(0));
    }

    @Test
    void invalidBodiesAreRefused() throws Exception {
        MockHttpSession session = loggedIn();
        for (String body : List.of(STAFF.replace("mona@example.com", "mona"), STAFF.replace("[11]", "[]"),
                STAFF.replace("\"userName\":\"mona\",", ""))) {
            mvc.perform(json(post("/Admin2/Staff/"), body).session(session)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Request validation failed"));
        }
        mvc.perform(json(put("/Admin2/Staff/approve-reject/5"), "{\"approvalStatus\":0}").session(session))
                .andExpect(status().isBadRequest());
        mvc.perform(json(put("/Admin2/Staff/enable-disable/5"), "{\"status\":-1}").session(session))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/Admin2/Staff/search"), "{}").session(session)).andExpect(status().isBadRequest());
        verifyNoInteractions(staffService);
    }

    @Test
    void searchAnswersTheLegacyPage() throws Exception {
        when(staffService.search(any(), any(), eq(1), eq(10))).thenReturn(new PaginatedResponse<>(
                List.of(new StaffRow(5, "Mona", "mona", 1, 1, "StaffUser", "Sales")), 1));
        mvc.perform(json(post("/Admin2/Staff/search?page=1&size=10"), "{\"status\":1,\"branchId\":null}").session(loggedIn()))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"staffId\":5,\"name\":\"Mona\",\"userName\":\"mona\",\"status\":1,"
                        + "\"approvalStatus\":1,\"userType\":\"StaffUser\",\"userRole\":\"Sales\"}],\"total\":1}"));
    }

    @Test
    void getAnswersTheLegacyBody() throws Exception {
        when(staffService.get(any(), eq(5))).thenReturn(new StaffDetails(4, List.of(5), List.of(11), List.of(21), 0,
                List.of(31), "Mona", "mona@example.com", true, "+20-1", "", true, false, "mona", -1, 1, "ok"));
        mvc.perform(get("/Admin2/Staff/5").session(loggedIn())).andExpect(status().isOk())
                .andExpect(content().string("{\"userType\":4,\"operatingCountryIds\":[5],\"branchIds\":[11],"
                        + "\"departmentIds\":[21],\"designationId\":0,\"roleIds\":[31],\"employeeName\":\"Mona\","
                        + "\"employeeEmail\":\"mona@example.com\",\"importPnrOption\":true,\"employeePhone\":\"+20-1\","
                        + "\"secondaryPhoneNumber\":\"\",\"isUndercut\":true,\"isUndercutBelowNetPrice\":false,"
                        + "\"userName\":\"mona\",\"approverList\":-1,\"approvalStatus\":1,\"remarks\":\"ok\"}"));
    }

    @Test
    void existenceChecks() throws Exception {
        MockHttpSession session = loggedIn();
        when(staffService.userNameExists("mona", null)).thenReturn(true);
        mvc.perform(get("/Admin2/Staff/isUserNameExist?userName=mona").session(session))
                .andExpect(status().isOk()).andExpect(content().string("true"));
        mvc.perform(get("/Admin2/Staff/isEmailExist?email=mona@example.com&userId=-1").session(session))
                .andExpect(status().isOk()).andExpect(content().string("false"));
        mvc.perform(get("/Admin2/Staff/isEmailExist?email=mona&userId=5").session(session))
                .andExpect(content().string("true"));
        mvc.perform(get("/Admin2/Staff/isEmailExist?email=mona@example.com&userId=0").session(session))
                .andExpect(status().isBadRequest()).andExpect(content().string("true"));
    }
}
