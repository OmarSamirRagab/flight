package com.odeysys.gds.galileo.nativecommand;

import com.odeysys.common.connector.NativeCommandConnector.Agent;
import com.odeysys.common.connector.NativeCommandConnector.CommandResult;
import com.odeysys.common.connector.NativeCommandConnector.CredentialOption;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.gds.SoapXml;
import com.odeysys.gds.galileo.GalileoSoap;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NativeCommandServiceTest {

    private static final Agent AGENT = new Agent(7, "AGN1", true);

    private final NativeCommandRepository repository = mock(NativeCommandRepository.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final GalileoSoap soap = mock(GalileoSoap.class);
    private final NativeCommandService service =
            new NativeCommandService(repository, accounts, soap, "https://uapi.example/uAPI/");

    @BeforeEach
    void setUp() {
        when(repository.credentials("AGN1")).thenReturn(List.of(new CredentialOption(42, "GAL")));
        when(accounts.findAccount(42)).thenReturn(Optional.of(new SupplierAccount(1, "Galileo", 1, 42, "GAL", "EGP", 0,
                1, 1, Map.of("userName", "u", "password", "p", "PCC", "66DQ", "targetBranch", "P1"))));
    }

    @Test
    void opensASession() {
        answer("<ter:CreateTerminalSessionRsp><com:HostToken> TOK </com:HostToken></ter:CreateTerminalSessionRsp>");
        assertThat(service.open(AGENT, 42)).isEqualTo("TOK");
        assertThat(request()).contains("<ter:CreateTerminalSessionReq AuthorizedBy=\"NjZEUQ\" TargetBranch=\"P1\" "
                + "Host=\"1G\">");

        answer("<ter:CreateTerminalSessionRsp/>");
        assertFails(() -> service.open(AGENT, 42), 500, NativeCommandService.NO_TOKEN);
    }

    @Test
    void sendsACommandAndReturnsItsLines() {
        answer("<ter:TerminalRsp><ter:TerminalCommandResponse><ter:Text>LINE 1</ter:Text><ter:Text/>"
                + "</ter:TerminalCommandResponse></ter:TerminalRsp>");

        assertThat(service.send(AGENT, 42, "T<1>", " A10JANCAI&DXB "))
                .isEqualTo(new CommandResult(true, null, List.of("LINE 1", "")));
        assertThat(request()).contains("<com:HostToken Host=\"1G\">T&lt;1&gt;</com:HostToken>",
                "<ter:TerminalCommand>A10JANCAI&amp;DXB</ter:TerminalCommand>");
    }

    @Test
    void refusesARestrictedCommandAnywhereInTheLine() {
        when(repository.isRestricted("ER", "AGN1")).thenReturn(true);
        assertFails(() -> service.send(AGENT, 42, "T", "ER"), 409, "Command is restricted!");
        assertFails(() -> service.send(AGENT, 42, "T", "R.X|ER"), 409, "Command is restricted!");
        verifyNoInteractions(soap);
    }

    @Test
    void onlyAgenciesWithTheConsoleAndTheirCredentials() {
        Agent without = new Agent(7, "AGN1", false);
        assertThatThrownBy(() -> service.credentials(without)).isInstanceOf(LegacyErrorModelException.class)
                .hasMessage("Not authorized");
        assertThatThrownBy(() -> service.open(without, 42)).isInstanceOf(LegacyErrorModelException.class);
        assertThatThrownBy(() -> service.open(AGENT, 43)).isInstanceOf(ForbiddenException.class)
                .hasMessage("The requested credential is not available for this agency");
        verifyNoInteractions(soap);
    }

    @Test
    void anEndedSessionIsA401ButClosesFine() {
        String fault = "<soap:Fault><faultstring>Could not locate Session Token</faultstring></soap:Fault>";
        when(soap.post(any(), isNull(), any())).thenThrow(HttpServerErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "", null, xml(fault), null));

        assertFails(() -> service.send(AGENT, 42, "T", "A"), 401, "Session error: Could not locate Session Token");
        assertThatCode(() -> service.close(AGENT, 42, "T")).doesNotThrowAnyException();
    }

    @Test
    void supplierErrors() {
        answer("<soap:Fault><faultstring>Invalid Branch</faultstring></soap:Fault>");
        assertFails(() -> service.send(AGENT, 42, "T", "A"), 401, "Authentication failed: Invalid Branch");
        answer("<soap:Fault><faultstring>HOST DOWN</faultstring></soap:Fault>");
        assertFails(() -> service.close(AGENT, 42, "T"), 500, "Supplier error: HOST DOWN");
        when(soap.post(any(), isNull(), any())).thenThrow(new HttpClientErrorException(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> service.open(AGENT, 42)).isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(403);
            assertThat(e.getMessage()).isEqualTo(NativeCommandService.TRY_AGAIN);
        });
    }

    @Test
    void aLostAnswerIsNotSentAgain() {
        when(soap.post(any(), isNull(), any())).thenThrow(new ResourceAccessException("Read timed out"));
        assertFails(() -> service.send(AGENT, 42, "T", "A"), 500, NativeCommandService.NO_ANSWER);
        verify(soap, times(1)).post(any(), isNull(), any());
    }

    @Test
    void aGatewayErrorMayHaveRunTheCommand() {
        when(soap.post(any(), isNull(), any())).thenThrow(HttpServerErrorException.create(
                HttpStatus.GATEWAY_TIMEOUT, "", null, "<html>".getBytes(StandardCharsets.UTF_8), null));
        assertFails(() -> service.send(AGENT, 42, "T", "A"), 500, NativeCommandService.NO_ANSWER);
        verify(soap, times(1)).post(any(), isNull(), any());
    }

    private static void assertFails(ThrowingCallable call, int status, String message) {
        assertThatThrownBy(call).isInstanceOfSatisfying(LegacyApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(status);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    private String request() {
        ArgumentCaptor<String> envelope = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<GalileoSoap.Access> access = ArgumentCaptor.forClass(GalileoSoap.Access.class);
        verify(soap).post(access.capture(), isNull(), envelope.capture());
        assertThat(access.getValue().url()).isEqualTo("https://uapi.example/uAPI/TerminalService");
        assertThat(SoapXml.parse(envelope.getValue().getBytes(StandardCharsets.UTF_8))).isPresent();
        return envelope.getValue();
    }

    private void answer(String body) {
        when(soap.post(any(), isNull(), any())).thenReturn(xml(body));
    }

    private static byte[] xml(String body) {
        return ("<soap:Envelope xmlns:soap=\"s\" xmlns:ter=\"t\" xmlns:com=\"c\"><soap:Body>" + body
                + "</soap:Body></soap:Envelope>").getBytes(StandardCharsets.UTF_8);
    }
}
