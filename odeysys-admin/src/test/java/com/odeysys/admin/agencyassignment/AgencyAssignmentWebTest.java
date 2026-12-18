package com.odeysys.admin.agencyassignment;

import com.odeysys.admin.agencyassignment.controller.AgencyAssignmentController;
import com.odeysys.admin.agencyassignment.dto.AssignmentDetails;
import com.odeysys.admin.agencyassignment.dto.AssignmentRequest;
import com.odeysys.admin.agencyassignment.dto.AssignmentRow;
import com.odeysys.admin.agencyassignment.service.AgencyAssignmentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.SecurityConfig;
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

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the agency assignment pages of the frontend send them. */
@WebMvcTest(controllers = AgencyAssignmentController.class, properties = {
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
class AgencyAssignmentWebTest {

    private static final String PATH = "/Admin2/agency-assignment";
    private static final String BODY =
            "{\"categoryId\":1,\"attributeId\":3,\"countryIds\":[20],\"branchIds\":[11],\"agencyIds\":[-11]}";
    private static final AssignmentRequest REQUEST = new AssignmentRequest(List.of(20), List.of(11), List.of(-11), 1, 3);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AgencyAssignmentService service;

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
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), get(PATH + "/5"), get(PATH + "/export?categoryIds=1"), post(PATH),
                put(PATH + "/5/overwrite"), patch(PATH + "/5/assign"), patch(PATH + "/5/unassign"), patch(PATH + "/5/status"))) {
            mvc.perform(request).andExpect(status().isTemporaryRedirect());
        }
    }

    @Test
    void searches() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.search(List.of(1, 2), List.of(3), -1, 2, 5)).thenReturn(
                new PaginatedResponse<>(List.of(new AssignmentRow(30, 1, "Classification", "C")), 6));
        mvc.perform(get(PATH + "?status=-1&categoryIds=1&categoryIds=2&attributeIds=3&size=5&page=2").session(session))
                .andExpect(status().isOk()).andExpect(content().string("{\"payload\":[{\"assignmentId\":30,\"status\":1,"
                        + "\"categoryName\":\"Classification\",\"attributeName\":\"C\"}],\"total\":6}"));
        mvc.perform(get(PATH).session(session)).andExpect(status().isOk());
        verify(service).search(null, null, 1, 1, 10);
    }

    @Test
    void sendsOne() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.get(30, true)).thenReturn(new AssignmentDetails(1, 3, List.of(new IdName(101, "Zed")),
                List.of(new IdName(11, "Cairo")), List.of(new IdName(20, "Egypt"))));
        when(service.get(30, false)).thenReturn(new AssignmentDetails(1, 3, null, null, null));
        mvc.perform(get(PATH + "/30?fullData=true").session(session)).andExpect(content().string(
                "{\"categoryId\":1,\"attributeId\":3,\"agencyIds\":[{\"id\":101,\"name\":\"Zed\"}],"
                        + "\"branchIds\":[{\"id\":11,\"name\":\"Cairo\"}],\"countryIds\":[{\"id\":20,\"name\":\"Egypt\"}]}"));
        mvc.perform(get(PATH + "/30?fullData=false").session(session)).andExpect(content().string(
                "{\"categoryId\":1,\"attributeId\":3,\"agencyIds\":null,\"branchIds\":null,\"countryIds\":null}"));
    }

    @Test
    void exports() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.export(List.of(1), List.of(3))).thenReturn(new LegacyXls("x", 18));
        mvc.perform(get(PATH + "/export?categoryIds=1&attributeIds=3").session(session)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.ms-excel"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Agency_Assignment_Report.xls\""));
        mvc.perform(get(PATH + "/export").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void changes() throws Exception {
        MockHttpSession session = loggedIn();
        when(service.create(any(), eq(REQUEST))).thenReturn(40);
        mvc.perform(json(post(PATH), session, BODY)).andExpect(status().isCreated()).andExpect(content().string("40"));
        mvc.perform(json(put(PATH + "/30/overwrite"), session, BODY)).andExpect(status().isNoContent());
        verify(service).overwrite(any(), eq(30), eq(REQUEST));
        mvc.perform(json(patch(PATH + "/30/assign"), session, BODY)).andExpect(status().isNoContent());
        verify(service).assign(any(), eq(30), eq(REQUEST));
        mvc.perform(json(patch(PATH + "/30/unassign"), session, BODY)).andExpect(status().isNoContent());
        verify(service).unassign(any(), eq(30), eq(REQUEST));
        mvc.perform(json(patch(PATH + "/30/status?status=0"), session, "{\"status\":0}")).andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(service).updateStatus(any(), eq(30), eq(0));
        mvc.perform(patch(PATH + "/30/status").session(session)).andExpect(status().isNoContent());
        verify(service).updateStatus(any(), eq(30), eq(null));
    }

    @Test
    void refuses() throws Exception {
        MockHttpSession session = loggedIn();
        for (String body : List.of("{}", BODY.replace("[11]", "[]"), BODY.replace("[-11]", "[]"), BODY.replace("[-11]", "[null]"),
                BODY.replace("\"categoryId\":1", "\"categoryId\":null"), BODY.replace("\"attributeId\":3", "\"attributeId\":null"))) {
            mvc.perform(json(post(PATH), session, body)).andExpect(status().isBadRequest());
        }
        doThrow(new ConflictException("taken")).when(service).assign(any(), eq(30), any());
        mvc.perform(json(patch(PATH + "/30/assign"), session, BODY)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("taken"));
    }
}
