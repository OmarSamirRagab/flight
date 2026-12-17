package com.odeysys.admin.department.controller;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.department.dto.DepartmentDetails;
import com.odeysys.admin.department.dto.DepartmentRow;
import com.odeysys.admin.department.dto.QueueItem;
import com.odeysys.admin.department.service.DepartmentService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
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

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DepartmentController.class, properties = {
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
class DepartmentControllerWebTest {

    private static final String BODY = "{\"departmentName\":\"Sales\",\"queueIds\":[1,3]}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DepartmentService departmentService;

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

    @Test
    void everyPathNeedsASession() throws Exception {
        mvc.perform(get("/Admin2/department/getQueueList")).andExpect(status().isTemporaryRedirect());
        mvc.perform(delete("/Admin2/department/deleteDepartment/5")).andExpect(status().isTemporaryRedirect());
        verifyNoInteractions(departmentService);
    }

    @Test
    void searchAnswersTheLegacyPage() throws Exception {
        when(departmentService.search(any(), eq("sal"), eq(1), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new DepartmentRow("Sales", 5, 1, 1)), 1));

        mvc.perform(get("/Admin2/department/searchDepartmentResult?status=1&departmentName=sal&size=10&page=1")
                        .session(loggedIn()))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"departmentName\":\"Sales\",\"departmentId\":5,"
                        + "\"status\":1,\"approvalStatus\":1}],\"total\":1}"));
    }

    @Test
    void searchNeedsAStatus() throws Exception {
        mvc.perform(get("/Admin2/department/searchDepartmentResult").session(loggedIn()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void literalPathsWinOverTheId() throws Exception {
        when(departmentService.queues()).thenReturn(List.of(new QueueItem("New Booking", 1)));
        when(departmentService.isDuplicate("Sales", null)).thenReturn(true);
        when(departmentService.get(5)).thenReturn(DepartmentDetails.UNKNOWN);

        mvc.perform(get("/Admin2/department/getQueueList").session(loggedIn()))
                .andExpect(content().string("[{\"name\":\"New Booking\",\"id\":1}]"));
        mvc.perform(get("/Admin2/department/check-duplicate?departmentName=Sales").session(loggedIn()))
                .andExpect(content().string("true"));
        mvc.perform(get("/Admin2/department/5").session(loggedIn()))
                .andExpect(content().string("{\"departmentName\":null,\"queueIds\":null,\"remarks\":null}"));
    }

    @Test
    void addAnswers201AndUpdate204WithoutABody() throws Exception {
        mvc.perform(post("/Admin2/department").session(loggedIn()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated()).andExpect(content().string(""));
        mvc.perform(put("/Admin2/department/5").session(loggedIn()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(departmentService).update(any(), eq(5), any());
    }

    @Test
    void anInvalidNameIsRefusedAndATakenOneIsAConflict() throws Exception {
        mvc.perform(post("/Admin2/department").session(loggedIn()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentName\":\"-x1\",\"queueIds\":[1]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed"));
        verifyNoInteractions(departmentService);

        doThrow(new ConflictException("Department already exist")).when(departmentService).add(any(), any());
        mvc.perform(post("/Admin2/department").session(loggedIn()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Department already exist"));
    }

    @Test
    void approvalAnswers204Or404WithoutABody() throws Exception {
        when(departmentService.approveOrReject(any(), eq(5), any())).thenReturn(true);

        mvc.perform(patch("/Admin2/department/approveOrReject/5").session(loggedIn())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvalStatus\":1,\"remarks\":\"ok\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(patch("/Admin2/department/approveOrReject/6").session(loggedIn())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvalStatus\":1,\"remarks\":\"ok\"}"))
                .andExpect(status().isNotFound()).andExpect(content().string(""));
    }

    @Test
    void statusAndDelete() throws Exception {
        mvc.perform(patch("/Admin2/department/activateOrDeactivate/5").session(loggedIn())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":0}"))
                .andExpect(status().isNoContent());
        verify(departmentService).changeStatus(5, 0);

        doThrow(new NotFoundException("This Department is not found ")).when(departmentService).delete(6);
        mvc.perform(delete("/Admin2/department/deleteDepartment/6").session(loggedIn()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("This Department is not found "));
    }
}
