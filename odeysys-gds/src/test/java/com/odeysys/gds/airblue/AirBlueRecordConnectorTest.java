package com.odeysys.gds.airblue;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.airblue.AirBlueServer.ACCOUNT;
import static com.odeysys.gds.airblue.AirBlueServer.cancelled;
import static org.assertj.core.api.Assertions.assertThat;

class AirBlueRecordConnectorTest {

    private static final String ERROR = "<Errors><Error Type=\"3\" ShortText=\"Booking is ticketed\" Code=\"49\"/>"
            + "</Errors>";

    private final AirBlueServer server = new AirBlueServer();
    private final AirBlueRecordConnector connector = new AirBlueRecordConnector(new AirBlueClient(server,
            AirBlueServer.URL));

    @AfterEach
    void nothingLeft() {
        assertThat(server.answers).isEmpty();
    }

    @Test
    void servesBothNames() {
        assertThat(connector.supports("AirBlue")).isTrue();
        assertThat(connector.supports("AirBlueKSA")).isTrue();
        assertThat(connector.supports("Galileo")).isFalse();
    }

    @Test
    void theTimeLimitIsNotAsked() {
        server.reset();
        assertThat(connector.timeLimit(ACCOUNT, "AB12CD")).isEmpty();
        assertThat(server.requests).isEmpty();
    }

    @Test
    void aCancelledPnrIsReleased() {
        server.reset(cancelled("Cancelled", "<Success/><UniqueID ID=\"AB12CD\"/>"));
        assertThat(connector.release(AirBlueServer.account("AirBlueKSA", Map.of()), " AB12CD ", null))
                .isEqualTo(new SupplierAnswer.Voided(List.of()));
        assertThat(server.actions).containsExactly("http://zapways.com/air/ota/2.0/Cancel");
        assertThat(server.requests.getFirst()).contains("<o:UniqueID ID=\"AB12CD\"/></o:cancelRQ>");
    }

    @Test
    void aClearRefusalIsARefusal() {
        server.reset(cancelled("Unsuccessful", ERROR), cancelled("RequestDenied", ""),
                AirBlueServer.fault("soap:Client", "Server was unable to read request"),
                new HttpClientErrorException(HttpStatus.UNAUTHORIZED));
        assertThat(connector.release(ACCOUNT, "AB12CD", null))
                .isEqualTo(new SupplierAnswer.Refused("Booking is ticketed"));
        assertThat(connector.release(ACCOUNT, "AB12CD", null)).isEqualTo(new SupplierAnswer.Refused(null));
        assertThat(connector.release(ACCOUNT, "AB12CD", null))
                .isEqualTo(new SupplierAnswer.Refused("Server was unable to read request"));
        assertThat(connector.release(ACCOUNT, "AB12CD", null)).isInstanceOf(SupplierAnswer.Refused.class);
    }

    @Test
    void anUnclearAnswerIsUnknown() {
        server.reset(cancelled("Pending", ""), cancelled("Cancelled", ERROR),
                AirBlueServer.envelope("<CancelResponse xmlns=\"http://zapways.com/air/ota/2.0\"/>"),
                new ResourceAccessException("t", new SocketTimeoutException("Read timed out")));
        for (int i = 0; i < 4; i++) {
            assertThat(connector.release(ACCOUNT, "AB12CD", null)).isInstanceOf(SupplierAnswer.Unknown.class);
        }
    }

    @Test
    void nothingIsSentWithoutPnrOrCredential() {
        server.reset();
        assertThat(connector.release(ACCOUNT, " ", null)).isEqualTo(new SupplierAnswer.Refused(null));
        assertThat(connector.release(AirBlueServer.account("AirBlue", Map.of("id", "")), "AB12CD", null))
                .isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(server.requests).isEmpty();
    }
}
