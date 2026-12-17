package com.odeysys.admin.agent;

import com.odeysys.admin.agency.controller.AgencyController;
import com.odeysys.admin.agency.dto.AgenciesOfBranchesRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalResult;
import com.odeysys.admin.agency.dto.AgencyNameAndCode;
import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.dto.AgencyStaffOption;
import com.odeysys.admin.agency.service.AgencyApprovalService;
import com.odeysys.admin.agency.service.AgencyDetailsService;
import com.odeysys.admin.agency.service.AgencyFormService;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.agent.controller.AgentController;
import com.odeysys.admin.agent.dto.AgentContact;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.agent.repository.AgentRepository.AgentFilter;
import com.odeysys.admin.agent.service.AgentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.SecurityConfig;
import com.odeysys.admin.file.controller.FileController;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.file.FileStore;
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

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The calls exactly as the agent pages of the frontend send them. */
@WebMvcTest(controllers = {AgentController.class, AgencyController.class, FileController.class}, properties = {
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
class AgentWebTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AgentService agentService;

    @MockitoBean
    private AgencyService agencyService;

    @MockitoBean
    private AgencyApprovalService approvalService;

    @MockitoBean
    private AgencyDetailsService detailsService;

    @MockitoBean
    private AgencyFormService formService;

    @MockitoBean
    private FileStore files;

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
    void needsASession() throws Exception {
        mvc.perform(get("/userManagement2/agent/?agentId=1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/userManagement2/agent/1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/userManagement2/agent/1")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/userManagement2/agent/1/status")).andExpect(status().isTemporaryRedirect());
        mvc.perform(post("/Admin2/agency/search")).andExpect(status().isTemporaryRedirect());
        mvc.perform(post("/Admin2/agency/")).andExpect(status().isTemporaryRedirect());
        mvc.perform(put("/Admin2/agency/7")).andExpect(status().isTemporaryRedirect());
        mvc.perform(multipart("/file/upload")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/download?url=/fstore/org/a.pdf")).andExpect(status().isTemporaryRedirect());
        mvc.perform(post("/Admin2/agency/by-branch")).andExpect(status().isTemporaryRedirect());
        mvc.perform(patch("/Admin2/agency/approveOrReject")).andExpect(status().isTemporaryRedirect());
    }

    @Test
    void search() throws Exception {
        when(agentService.search(any(), eq(new AgentFilter(201, "Mona A", "+20-1000000001", "m@x.com")), eq(1), eq(10)))
                .thenReturn(new PaginatedResponse<>(List.of(new AgentRow(30, "Mona A", "+20-1000000001", "m@x.com", null,
                        "Agency Owner", 1, 2, 0, "", null)), 1));
        MockHttpSession session = loggedIn();
        mvc.perform(get(URI.create("/userManagement2/agent/?agentId=201&fullName=Mona%20A&phone=%2B20-1000000001"
                        + "&email=m@x.com&size=10&page=1")).session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"agentId\":30,\"agentName\":\"Mona A\","
                        + "\"contactNo\":\"+20-1000000001\",\"emailId\":\"m@x.com\",\"dateJoining\":null,"
                        + "\"position\":\"Agency Owner\",\"status\":1,\"creditLimit\":2,\"targetAmount\":0,\"docId\":\"\","
                        + "\"address\":null}],\"total\":1}"));
        mvc.perform(get("/userManagement2/agent/").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void readAndUpdate() throws Exception {
        when(agentService.get(any(), eq(30))).thenReturn(new AgentContact(30, "Mona", "+20-1000000001", "m@x.com", "+20"));
        MockHttpSession session = loggedIn();
        mvc.perform(get("/userManagement2/agent/30").session(session)).andExpect(status().isOk())
                .andExpect(content().string("{\"id\":30,\"firstName\":\"Mona\",\"mobileNo\":\"+20-1000000001\","
                        + "\"email\":\"m@x.com\",\"phoneCode\":\"+20\"}"));
        String body = "{\"firstName\":\"Mona\",\"email\":\"n@x.com\",\"mobileNo\":\"+20-1000000002\"}";
        mvc.perform(patch("/userManagement2/agent/30").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isNoContent());
        doThrow(new ConflictException("Email already exists")).when(agentService).update(any(), eq(30),
                eq(new AgentContact(null, "Mona", "+20-1000000002", "n@x.com", null)));
        mvc.perform(patch("/userManagement2/agent/30").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(body)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email already exists"));
    }

    @Test
    void changeStatus() throws Exception {
        MockHttpSession session = loggedIn();
        mvc.perform(patch("/userManagement2/agent/30/status").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":0}")).andExpect(status().isNoContent());
        verify(agentService).changeStatus(any(), eq(30), eq(0));
        for (String wrong : List.of("{}", "{\"status\":2}")) {
            mvc.perform(patch("/userManagement2/agent/30/status").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content(wrong)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void agencySearch() throws Exception {
        when(agencyService.search(any(), eq(new AgencySearchRequest("alp", null, null, null, null, null, 1)), isNull(),
                isNull(), isNull())).thenReturn(new PaginatedResponse<>(List.of(new AgencyRow(201, "Alpha", "AGN1", "Egypt",
                "Cairo", "Main", 1, 1)), 1));
        MockHttpSession session = loggedIn();
        mvc.perform(post("/Admin2/agency/search?").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":1,\"agencyName\":\"alp\"}")).andExpect(status().isOk())
                .andExpect(content().string("{\"payload\":[{\"id\":201,\"name\":\"Alpha\",\"code\":\"AGN1\","
                        + "\"countryName\":\"Egypt\",\"cityName\":\"Cairo\",\"branchName\":\"Main\",\"status\":1,"
                        + "\"approvalStatus\":1}],\"total\":1}"));
        mvc.perform(post("/Admin2/agency/search").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void agencyDropDowns() throws Exception {
        when(agencyService.ofBranches(any(), eq(new AgenciesOfBranchesRequest(List.of(101), null)), eq("SortByName"),
                isNull())).thenReturn(List.of(new AgencyOption(201, "Alpha", "AGN1")));
        when(agencyService.active(any())).thenReturn(List.of(new AgencyNameAndCode("Alpha", "AGN1")));
        when(agencyService.staff(any(), eq(List.of(201)))).thenReturn(List.of(new AgencyStaffOption(30, "Mona")));
        when(agencyService.nameExists(101, "Alpha A", 201)).thenReturn(true);
        when(agencyService.products()).thenReturn(List.of(new IdName(1, "Flight")));
        MockHttpSession session = loggedIn();
        mvc.perform(post("/Admin2/agency/by-branch?sorted=SortByName").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"branchIds\":[101]}")).andExpect(status().isOk())
                .andExpect(content().string("[{\"id\":201,\"name\":\"Alpha\",\"code\":\"AGN1\"}]"));
        mvc.perform(get("/Admin2/agency/agencies").session(session)).andExpect(status().isOk())
                .andExpect(content().string("[{\"agencyName\":\"Alpha\",\"agencyCode\":\"AGN1\"}]"));
        mvc.perform(post("/Admin2/agency/staff").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agencyIds\":[201]}")).andExpect(status().isOk())
                .andExpect(content().string("[{\"userStaffId\":30,\"userStaffName\":\"Mona\"}]"));
        mvc.perform(get("/Admin2/agency/is-unique-name?branchId=101&agencyName=Alpha A&agencyId=201").session(session))
                .andExpect(status().isOk()).andExpect(content().string("true"));
        mvc.perform(get("/Admin2/agency/is-unique-name?agencyName=A").session(session)).andExpect(status().isBadRequest());
        mvc.perform(get("/Admin2/agency/product-options").session(session)).andExpect(status().isOk())
                .andExpect(content().string("[{\"id\":1,\"name\":\"Flight\"}]"));
    }

    @Test
    void unknownAgency() throws Exception {
        when(detailsService.get(any(), eq(7))).thenThrow(new NotFoundException("Agency with id 7 not found."));
        mvc.perform(get("/Admin2/agency/7")).andExpect(status().isTemporaryRedirect());
        mvc.perform(get("/Admin2/agency/7").session(loggedIn())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Agency with id 7 not found."));
    }

    @Test
    void agencyForm() throws Exception {
        MockHttpSession session = loggedIn();
        String json = "{\"name\":\"Nile\",\"branchId\":3,\"iata\":null,\"transferPnrOption\":null,\"checked\":true,"
                + "\"documents\":[{\"docId\":\"x\",\"startDate\":\"2026-01-31\",\"endDate\":null}]}";
        mvc.perform(post("/Admin2/agency/").session(session).header("Idempotency-Key", "k1")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        ArgumentCaptor<AgencyRequest> sent = ArgumentCaptor.forClass(AgencyRequest.class);
        verify(formService).add(any(), sent.capture(), eq("k1"));
        assertThat(sent.getValue().name()).isEqualTo("Nile");
        assertThat(sent.getValue().documents()).containsExactly(new AgencyRequest.Document("x", LocalDate.of(2026, 1, 31), null));

        mvc.perform(put("/Admin2/agency/7").session(session).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isNoContent());
        verify(formService).update(any(), eq(7), eq(sent.getValue()));
        doThrow(new ConflictException("taken")).when(formService).update(any(), eq(8), any());
        mvc.perform(put("/Admin2/agency/8").session(session).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("taken"));
    }

    @Test
    void files() throws Exception {
        when(files.upload(any())).thenReturn("the-uuid");
        mvc.perform(multipart("/file/upload").file("file", new byte[]{1}).session(loggedIn())).andExpect(status().isOk())
                .andExpect(content().string("{\"uuid\":\"the-uuid\"}"));
        when(files.find("/fstore/no.pdf")).thenReturn(Optional.empty());
        when(files.fallback("/fstore/not-found.jpg")).thenReturn(Optional.empty());
        mvc.perform(get("/download?url=/fstore/no.pdf").session(loggedIn())).andExpect(status().isOk());
    }

    @Test
    void agencyApproval() throws Exception {
        when(approvalService.approveOrReject(any(), eq(new AgencyApprovalRequest("AGN1", 1, "ok"))))
                .thenReturn(new AgencyApprovalResult("Agency Approved Successfully!!", true));
        MockHttpSession session = loggedIn();
        mvc.perform(patch("/Admin2/agency/approveOrReject").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AGN1\",\"remarks\":\"ok\",\"approvalStatus\":1}")).andExpect(status().isOk())
                .andExpect(content().string("{\"statusMessage\":\"Agency Approved Successfully!!\",\"success\":true}"));
        for (String wrong : List.of("{\"code\":\"AGN1\"}", "{\"code\":\"AGN1\",\"approvalStatus\":3}",
                "{\"approvalStatus\":1}")) {
            mvc.perform(patch("/Admin2/agency/approveOrReject").session(session).contentType(MediaType.APPLICATION_JSON)
                    .content(wrong)).andExpect(status().isBadRequest());
        }
    }
}
