package com.odeysys.portal.bookingdetails.controller;

import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.bookingdetails.service.SupplierRecordService;
import com.odeysys.common.config.CommonInfrastructureConfig;
import com.odeysys.common.config.JacksonCompatibilityConfig;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.nativecommand.NativeCommandRepository.CredentialOption;
import com.odeysys.common.nativecommand.NativeCommandService;
import com.odeysys.common.security.SessionAttributes;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.SecurityConfig;
import com.odeysys.portal.nativecommand.controller.NativeCommandController;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Wire format of time limit, release PNR and the command console. */
@WebMvcTest(controllers = {TimeLimitController.class, ReleasePnrController.class, NativeCommandController.class},
        properties = {
                "odeysys.portal.release-pnr.enabled=true",
                "odeysys.portal.native-command.enabled=true",
                "odeysys.web.allowed-origins=https://portal.example",
                "odeysys.web.correlation-header=X-Correlation-Id",
                "odeysys.security.login-attempts.max-attempts=5",
                "odeysys.security.login-attempts.lock-time=30",
                "odeysys.security.login-attempts.lock-unit=MINUTES"})
@Import({SecurityConfig.class, CommonInfrastructureConfig.class, JacksonCompatibilityConfig.class})
class SupplierActionsWebTest {

    private static final LocalDateTime PASSWORD_CHANGED = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SupplierRecordService records;

    @MockitoBean
    private NativeCommandService console;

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
        session.setAttribute(SessionAttributes.LOGGEDIN_USER, PortalSessionUser.builder().userId(7).userAlias("mona")
                .agentType(1).agencyCode("AGN1").agencyId("40").branchId("3").nativeCommand(true).products(List.of())
                .build());
        session.setAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE, PASSWORD_CHANGED);
    }

    @Test
    void timeLimitAsTheFrontendCallsIt() throws Exception {
        when(records.timeLimit("ORD1", "SP1", "AGN1")).thenReturn(new TimeLimitResponse(null, "b", "c"));

        mvc.perform(get("/v2/bookingDetails2/timeLimit/?&orderId=ORD1&agencyId=AGN1&gdsPnr=SP1&ticketPccId=4")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        "{\"latestTicketingTime\":null,\"trueLastDateToTicket\":\"b\",\"vendorTimeLimit\":\"c\"}"));
    }

    @Test
    void releasePnr() throws Exception {
        when(records.release(5, new SupplierRecordService.Agent(7, "mona", 1, "AGN1", 40, 3)))
                .thenReturn(ActionResponse.of(0, "ok", false));
        when(records.release(6, new SupplierRecordService.Agent(7, "mona", 1, "AGN1", 40, 3)))
                .thenThrow(new ConflictException("once"));

        release("{\"flightId\":5}").andExpect(status().isOk()).andExpect(content().string(
                "{\"dateTime\":null,\"status\":0,\"error\":null,\"code\":null,\"message\":\"ok\",\"url\":null,"
                        + "\"haveError\":false}"));
        release("{\"flightId\":6}").andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("once"));
        release("{\"flightId\":\"5\"}").andExpect(status().isBadRequest());
    }

    @Test
    void commandConsole() throws Exception {
        when(console.credentials(any())).thenReturn(List.of(new CredentialOption(42, "GAL")));
        when(console.open(new NativeCommandService.Agent(7, "AGN1", true), 42)).thenReturn("TOK");

        mvc.perform(get("/v2/native-command/credentials/by-supplier?supplierId=1").session(session))
                .andExpect(content().string("[{\"id\":42,\"name\":\"GAL\"}]"));
        console("open", "{\"credentialId\":42}").andExpect(content().string("{\"hostToken\":\"TOK\"}"));
    }

    @Test
    void commandConsoleNeedsItsFields() throws Exception {
        console("send", "{\"credentialId\":42,\"hostToken\":\"T\",\"command\":\" \"}")
                .andExpect(status().isBadRequest());
        console("open", "{}").andExpect(status().isBadRequest());
        verifyNoInteractions(console);
    }

    private org.springframework.test.web.servlet.ResultActions release(String body) throws Exception {
        return mvc.perform(post("/v2/bookingDetails2/releasePnr").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions console(String path, String body) throws Exception {
        return mvc.perform(post("/v2/native-command/" + path).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
