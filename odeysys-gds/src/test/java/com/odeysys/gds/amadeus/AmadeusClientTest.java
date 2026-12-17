package com.odeysys.gds.amadeus;

import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.amadeus.AmadeusServer.ACCOUNT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class AmadeusClientTest {

    private static final String RETRIEVE = "PNR_Retrieve_action";

    private final AmadeusServer server = new AmadeusServer();
    private final AmadeusClient client = new AmadeusClient(server);

    @AfterEach
    void everySessionIsSignedOut() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    @Test
    void aStatelessCallCarriesTheLogin(CapturedOutput output) {
        server.reset(AmadeusServer.envelope("<PNR_Reply/>"));
        assertThat(client.stateless(ACCOUNT, RETRIEVE, "<PNR_Retrieve/>")).isInstanceOf(SoapReply.Answer.class);
        assertThat(server.actions).containsExactly("http://webservices.amadeus.com/PNR_Retrieve");
        String request = server.requests.getFirst();
        Document document = SoapXml.parse(request.getBytes(StandardCharsets.UTF_8)).orElseThrow();
        assertThat(request).contains("<oas:Username>WSAGENT</oas:Username>", "PseudoCityCode=\"CAIEG2100\"",
                "<add:To xmlns:add=\"http://www.w3.org/2005/08/addressing\">https://amadeus.example/1ASIWTEST</add:To>",
                "<soapenv:Body><PNR_Retrieve/></soapenv:Body>").doesNotContain("hidden", "awsse:Session");
        byte[] nonce = Base64.getDecoder().decode(text(document, "Nonce"));
        assertThat(text(document, "Password"))
                .isEqualTo(AmadeusClient.digest(nonce, text(document, "Created"), "hidden&1"));
        assertThat(server.opened).isZero();
        assertThat(output.getAll()).doesNotContain("hidden", "WSAGENT");
    }

    @Test
    void theDigestIsTheWsSecurityOne() {
        // SHA-1 of "" is da39a3ee..., so the digest of an empty nonce and created is SHA-1 of those 20 bytes.
        assertThat(AmadeusClient.digest(new byte[0], "", "")).isEqualTo("vhvewKp0tNyweZQ+cFKAlsyphfg=");
    }

    @Test
    void aSessionStartsWithItsFirstCallAndIsSignedOut(CapturedOutput output) {
        server.reset(AmadeusServer.envelope("<PNR_Reply/>"), AmadeusServer.envelope("<Fare_PricePNRWithBookingClassReply/>"));
        try (AmadeusClient.Session session = client.open(ACCOUNT, RETRIEVE, "Fare_PricePNRWithBookingClass_action")) {
            assertThat(server.requests).isEmpty();
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>")).isInstanceOf(SoapReply.Answer.class);
            assertThat(session.call("Fare_PricePNRWithBookingClass_action", "<Fare_PricePNRWithBookingClass/>"))
                    .isInstanceOf(SoapReply.Answer.class);
            assertThat(session.toString()).doesNotContain("SECRET", AmadeusServer.SESSION);
        }
        assertThat(server.opened).isEqualTo(1);
        assertThat(server.requests.getFirst()).contains("TransactionStatusCode=\"Start\"", "<oas:UsernameToken");
        assertThat(server.requests.get(1)).contains("<awsse:SessionId>" + AmadeusServer.SESSION + "</awsse:SessionId>",
                "<awsse:SequenceNumber>2</awsse:SequenceNumber>", AmadeusServer.TOKEN).doesNotContain("UsernameToken");
        assertThat(output.getAll()).doesNotContain("SECRET", AmadeusServer.SESSION, "hidden");
    }

    @Test
    void aSessionIsSignedOutAfterAnException() {
        server.reset(AmadeusServer.envelope("<PNR_Reply/>"));
        assertThatThrownBy(() -> {
            try (AmadeusClient.Session session = client.open(ACCOUNT, RETRIEVE)) {
                session.call(RETRIEVE, "<PNR_Retrieve/>");
                throw new IllegalStateException("boom");
            }
        }).hasMessage("boom");
        assertThat(server.closed).isEqualTo(1);
    }

    @Test
    void anUnusedSessionSendsNothing() {
        server.reset();
        client.open(ACCOUNT, RETRIEVE).close();
        assertThat(server.opened).isZero();
    }

    @Test
    void aFaultInTheSessionKeepsTheSequence() {
        server.reset(AmadeusServer.envelope("<PNR_Reply/>"), AmadeusServer.fault("soap:Server", "11|Session|"),
                AmadeusServer.envelope("<PNR_Reply/>"));
        try (AmadeusClient.Session session = client.open(ACCOUNT, RETRIEVE)) {
            session.call(RETRIEVE, "<PNR_Retrieve/>");
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>")).isInstanceOf(SoapReply.Fault.class);
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>")).isInstanceOf(SoapReply.Answer.class);
        }
        assertThat(server.requests.get(2)).contains("<awsse:SequenceNumber>3</awsse:SequenceNumber>");
    }

    @Test
    void aStartWithoutSessionLosesTheSession(CapturedOutput output) {
        List<String> sent = new ArrayList<>();
        AmadeusClient refusing = new AmadeusClient(new AmadeusSoap() {
            @Override
            byte[] post(String url, int connect, int read, String action, String envelope) {
                sent.add(envelope);
                return AmadeusServer.fault("soap:Client", "Security error: hidden").getBytes();
            }
        });
        try (AmadeusClient.Session session = refusing.open(ACCOUNT, RETRIEVE)) {
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>")).isInstanceOf(SoapReply.Fault.class);
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>"))
                    .isEqualTo(new SoapReply.NoAnswer("no Amadeus session", false));
        }
        assertThat(sent).hasSize(1);
        assertThat(output.getAll()).contains("[AmadeusClient][session]", "fault soap:Client").doesNotContain("hidden");
    }

    @Test
    void aSessionGivenWithAnHttpErrorIsSignedOut() {
        AmadeusServer failing = new AmadeusServer() {
            @Override
            byte[] post(String url, int connect, int read, String action, String envelope) {
                byte[] answer = super.post(url, connect, read, action, envelope);
                if (envelope.contains("Start")) {
                    throw new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR, "x", answer, null);
                }
                return answer;
            }
        };
        failing.reset(AmadeusServer.fault("soap:Server", "PNR LOCKED"));
        try (AmadeusClient.Session session = new AmadeusClient(failing).open(ACCOUNT, RETRIEVE)) {
            assertThat(session.call(RETRIEVE, "<PNR_Retrieve/>")).isEqualTo(new SoapReply.Fault("soap:Server", "PNR LOCKED"));
        }
        assertThat(failing.opened).isEqualTo(1);
        assertThat(failing.closed).isEqualTo(1);
        server.reset();
    }

    @Test
    void aFailedSignOutIsNotAFailure(CapturedOutput output) {
        AmadeusServer silent = new AmadeusServer() {
            @Override
            byte[] post(String url, int connect, int read, String action, String envelope) {
                if (envelope.contains("Security_SignOut")) {
                    throw new ResourceAccessException("t", new SocketTimeoutException("Read timed out"));
                }
                return super.post(url, connect, read, action, envelope);
            }
        };
        silent.reset(AmadeusServer.envelope("<PNR_Reply/>"));
        try (AmadeusClient.Session session = new AmadeusClient(silent).open(ACCOUNT, RETRIEVE)) {
            session.call(RETRIEVE, "<PNR_Retrieve/>");
        }
        assertThat(output.getAll()).contains("[AmadeusClient][close]");
    }

    @Test
    void anIncompleteCredentialSendsNothing() {
        server.reset();
        assertThatThrownBy(() -> client.stateless(AmadeusServer.account(Map.of("password", " ")), RETRIEVE, "<X/>"))
                .isInstanceOf(AmadeusClient.SessionException.class).hasMessageNotContaining("password");
        assertThatThrownBy(() -> client.open(ACCOUNT, "Missing_action"))
                .isInstanceOf(AmadeusClient.SessionException.class);
        assertThat(server.requests).isEmpty();
    }

    @Test
    void theLoginIsEscaped() {
        server.reset(AmadeusServer.envelope("<PNR_Reply/>"));
        client.stateless(AmadeusServer.account(Map.of("userId", "A&B")), RETRIEVE, "<X/>");
        assertThat(server.requests.getFirst()).contains("<oas:Username>A&amp;B</oas:Username>");
    }

    private static String text(Document document, String name) {
        return SoapXml.first(document, name).map(Element::getTextContent).orElseThrow();
    }
}
