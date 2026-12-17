package com.odeysys.gds.sabre;

import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.sabre.SabreServer.ACCOUNT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class SabreClientTest {

    private final SabreServer server = new SabreServer();
    private final SabreClient client = new SabreClient(server);

    @Test
    void theSessionCarriesTheTokenAndIsClosed() {
        server.reset(SabreServer.done("X"));
        try (SabreClient.Session session = client.open(ACCOUNT, "GetReservation_Action")) {
            assertThat(session.call("GetReservation_Action", "<X/>")).isInstanceOf(SoapReply.Answer.class);
            assertThat(session.toString()).doesNotContain("SECRET");
        }
        assertThat(server.opened).isEqualTo(1);
        assertThat(server.closed).isEqualTo(1);
        String request = server.requests.getFirst();
        assertThat(SoapXml.parse(request.getBytes())).isPresent();
        assertThat(request).contains("<mes:CPAId>A1B2</mes:CPAId>", "<mes:Action>GetReservationLLSRQ</mes:Action>",
                SabreServer.TOKEN).doesNotContain("hidden", "agent");
    }

    @Test
    void theSessionIsClosedAfterAnException() {
        server.reset();
        assertThatThrownBy(() -> {
            try (SabreClient.Session ignored = client.open(ACCOUNT)) {
                throw new IllegalStateException("boom");
            }
        }).hasMessage("boom");
        assertThat(server.closed).isEqualTo(1);
    }

    @Test
    void theLoginIsEscapedAndNeverLogged(CapturedOutput output) {
        List<String> sent = new ArrayList<>();
        SabreClient refusing = new SabreClient(new SabreSoap() {
            @Override
            byte[] post(String url, int connect, int read, String envelope) {
                sent.add(envelope);
                return SabreServer.fault("soap-env:Client.AuthenticationFailed", "Bad password hidden&amp;1").getBytes();
            }
        });
        assertThatThrownBy(() -> refusing.open(ACCOUNT)).isInstanceOf(SabreClient.SessionException.class)
                .hasMessageNotContaining("hidden");
        assertThat(sent).singleElement().satisfies(xml -> assertThat(xml).contains(
                "<wsse:Username>agent</wsse:Username><wsse:Password>hidden&amp;1</wsse:Password>"));
        SabreClient failing = new SabreClient(new SabreSoap() {
            @Override
            byte[] post(String url, int connect, int read, String envelope) {
                throw new HttpServerErrorException(HttpStatus.BAD_GATEWAY, "x", envelope.getBytes(), null);
            }
        });
        assertThatThrownBy(() -> failing.open(ACCOUNT)).isInstanceOf(SabreClient.SessionException.class);
        assertThat(output.getAll()).contains("[SabreClient][open]").doesNotContain("hidden", "SECRET", "agent");
    }

    @Test
    void anIncompleteCredentialSendsNothing() {
        server.reset();
        assertThatThrownBy(() -> client.open(SabreServer.account(Map.of("plain_password", " "))))
                .isInstanceOf(SabreClient.SessionException.class);
        assertThatThrownBy(() -> client.open(ACCOUNT, "Missing_Action"))
                .isInstanceOf(SabreClient.SessionException.class);
        assertThat(server.opened).isZero();
    }

    @Test
    void aFailedCloseIsNotAFailure() {
        SabreServer silent = new SabreServer() {
            @Override
            byte[] post(String url, int connect, int read, String envelope) {
                if (envelope.contains("SessionCloseRQ")) {
                    throw new ResourceAccessException("t", new SocketTimeoutException("Read timed out"));
                }
                return super.post(url, connect, read, envelope);
            }
        };
        new SabreClient(silent).open(ACCOUNT).close();
        assertThat(silent.opened).isEqualTo(1);
    }

    @Test
    void whatAnAnswerSays() {
        assertThat(status(SabreServer.done("A"))).isEqualTo(new SabreStatus(true, null, true));
        assertThat(status(SabreServer.refused("A", "NO NAMES"))).isEqualTo(new SabreStatus(false, "NO NAMES", true));
        assertThat(status(SabreServer.refused("A", "x").replace("BusinessLogic", "Transport")).certain()).isFalse();
        assertThat(status(SabreServer.result("A", "Incomplete", "")).certain()).isFalse();
        assertThat(status(SabreServer.envelope("<A/>"))).isEqualTo(new SabreStatus(false, null, false));
        assertThat(status(SabreServer.fault("soap-env:Client.Invalid", "BAD")).certain()).isTrue();
        assertThat(status(SabreServer.fault("soap-env:Server", "BAD")).certain()).isFalse();
    }

    private static SabreStatus status(String xml) {
        return SabreStatus.of(SoapReply.of(xml::getBytes, null));
    }

    @Test
    void aDocumentTypeIsRefused() {
        assertThat(SoapReply.of(() -> "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///c:/x\">]><a>&x;</a>".getBytes(), null))
                .isEqualTo(new SoapReply.NoAnswer("unreadable answer", true));
    }
}
