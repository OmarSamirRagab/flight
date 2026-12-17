package com.odeysys.gds.airblue;

import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;

import java.util.Map;

import static com.odeysys.gds.airblue.AirBlueServer.ACCOUNT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class AirBlueClientTest {

    private final AirBlueServer server = new AirBlueServer();
    private final AirBlueClient client = new AirBlueClient(server, AirBlueServer.URL);

    @Test
    void aRequestCarriesTheAgentAndTheAction(CapturedOutput output) {
        server.reset(AirBlueServer.cancelled("Cancelled", ""));
        assertThat(client.call(ACCOUNT, "Cancel", "cancelRQ", "<o:UniqueID ID=\"AB12CD\"/>"))
                .isInstanceOf(SoapReply.Answer.class);
        assertThat(server.actions).containsExactly("http://zapways.com/air/ota/2.0/Cancel");
        String request = server.requests.getFirst();
        assertThat(SoapXml.parse(request.getBytes())).isPresent();
        assertThat(request).contains("<z:Cancel xmlns:z=\"http://zapways.com/air/ota/2.0\"><o:cancelRQ xmlns:o=\""
                        + "http://www.opentravel.org/OTA/2003/05\" EchoToken=\"ECHO-1\" Target=\"Test\" Version=\"2.0\">",
                "<o:Source ERSP_UserID=\"SECRET-USER&amp;1\"><o:RequestorID ID=\"AGENT-ID\" Type=\"29\"/>",
                "</o:POS><o:UniqueID ID=\"AB12CD\"/></o:cancelRQ></z:Cancel>");
        assertThat(output.getAll()).doesNotContain("SECRET", "AGENT-ID");
    }

    @Test
    void anIncompleteCredentialSendsNothing(CapturedOutput output) {
        server.reset();
        assertThatThrownBy(() -> client.call(AirBlueServer.account("AirBlue", Map.of("ERSPUserID", " ")), "Cancel",
                "cancelRQ", "")).isInstanceOf(AirBlueClient.CredentialException.class);
        assertThatThrownBy(() -> client.call(AirBlueServer.account("AirBlue", Map.of("version", "two")), "Cancel",
                "cancelRQ", "")).isInstanceOf(AirBlueClient.CredentialException.class);
        assertThat(server.requests).isEmpty();
        assertThat(output.getAll()).contains("[AirBlueClient]").doesNotContain("SECRET");
    }

    @Test
    void faultsAndFailuresAreKept() {
        server.reset(AirBlueServer.fault("soap:Client", "Invalid"),
                new HttpServerErrorException(HttpStatus.BAD_GATEWAY, "x", "<html/>".getBytes(), null));
        assertThat(client.call(ACCOUNT, "Cancel", "cancelRQ", "")).isEqualTo(new SoapReply.Fault("soap:Client",
                "Invalid"));
        assertThat(client.call(ACCOUNT, "Cancel", "cancelRQ", "")).isInstanceOf(SoapReply.NoAnswer.class);
    }

    @Test
    void bothNamesAreAirBlue() {
        assertThat(AirBlueClient.supports("AirBlue")).isTrue();
        assertThat(AirBlueClient.supports("airblueksa")).isTrue();
        assertThat(AirBlueClient.supports("Sabre")).isFalse();
        assertThat(AirBlueClient.supports(null)).isFalse();
    }
}
