package com.odeysys.gds.amadeus;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.amadeus.AmadeusServer.ACCOUNT;
import static org.assertj.core.api.Assertions.assertThat;

class AmadeusRecordConnectorTest {

    private final AmadeusServer server = new AmadeusServer();
    private final AmadeusRecordConnector connector = new AmadeusRecordConnector(new AmadeusClient(server));

    @AfterEach
    void nothingLeft() {
        assertThat(server.answers).isEmpty();
        assertThat(server.opened).isZero();
    }

    @Test
    void supportsAmadeusOnly() {
        assertThat(connector.supports("amadeus")).isTrue();
        assertThat(connector.supports("Sabre")).isFalse();
    }

    @Test
    void theTimeLimitComesFromTheTicketingElementAndTheAirline() {
        server.reset(AmadeusServer.resource("reservation.xml"));
        assertThat(connector.timeLimit(ACCOUNT, " abc123 ")).contains(new TimeLimitResponse("2027-01-15 23:59:00",
                null, "TO MS BY 14JAN 1200 CAI OTHERWISE WILL BE XLD\nMS CANCELLATION DUE TO NO TICKET"));
        assertThat(server.actions).containsExactly("http://webservices.amadeus.com/PNR_Retrieve");
        assertThat(server.requests.getFirst()).contains("<controlNumber>abc123</controlNumber>",
                "<retrieve><type>2</type></retrieve>");
    }

    @Test
    void aPnrWithoutLimitsHasNone() {
        server.reset(AmadeusServer.envelope(pnr("ABC123", "")));
        assertThat(connector.timeLimit(ACCOUNT, "ABC123")).contains(new TimeLimitResponse(null, null, null));
    }

    @Test
    void noRecordNoTimeLimit() {
        server.reset(AmadeusServer.fault("soap:Server", "284|Application|SECURED PNR"),
                AmadeusServer.envelope(pnr("OTHER1", "")), new ResourceAccessException("t"));
        assertThat(connector.timeLimit(ACCOUNT, "ABC123")).isEmpty();
        assertThat(connector.timeLimit(ACCOUNT, "ABC123")).isEmpty();
        assertThat(connector.timeLimit(ACCOUNT, "ABC123")).isEmpty();
        assertThat(connector.timeLimit(ACCOUNT, " ")).isEmpty();
        assertThat(connector.timeLimit(AmadeusServer.account(Map.of("PNR_Retrieve_action", "")), "ABC123")).isEmpty();
    }

    @Test
    void aCancelledPnrIsReleased() {
        server.reset(AmadeusServer.envelope(pnr("ABC123", "")));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isEqualTo(new SupplierAnswer.Voided(List.of()));
        assertThat(server.actions).containsExactly("http://webservices.amadeus.com/PNR_cancel");
        assertThat(server.requests.getFirst()).contains("<PNR_Cancel><reservationInfo><reservation><controlNumber>"
                + "ABC123</controlNumber>", "<optionCode>10</optionCode>", "<entryType>I</entryType>");
    }

    @Test
    void anErrorIsARefusal() {
        String error = "<generalErrorInfo><errorOrWarningCodeDetails><errorDetails><errorCode>8111</errorCode>"
                + "<errorCategory>EC</errorCategory></errorDetails></errorOrWarningCodeDetails><errorWarningDescription>"
                + "<freeText>RESTRICTED</freeText></errorWarningDescription></generalErrorInfo>";
        String warning = error.replace(">EC<", ">WEC<").replace("RESTRICTED", "CHECK");
        server.reset(AmadeusServer.envelope(pnr("ABC123", error)), AmadeusServer.fault("soap:Client", "INVALID"),
                AmadeusServer.envelope(pnr("ABC123", warning)));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isEqualTo(new SupplierAnswer.Refused("RESTRICTED"));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isEqualTo(new SupplierAnswer.Refused("INVALID"));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isEqualTo(new SupplierAnswer.Voided(List.of()));
    }

    @Test
    void anUnclearAnswerIsUnknown() {
        server.reset(AmadeusServer.resource("reservation.xml"), AmadeusServer.envelope(pnr("OTHER1", "")),
                AmadeusServer.envelope("<Other/>"),
                new ResourceAccessException("t", new SocketTimeoutException("Read timed out")));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isInstanceOf(SupplierAnswer.Unknown.class);
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isInstanceOf(SupplierAnswer.Unknown.class);
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isInstanceOf(SupplierAnswer.Unknown.class);
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isInstanceOf(SupplierAnswer.Unknown.class);
    }

    @Test
    void nothingSentIsARefusal() {
        server.reset(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));
        assertThat(connector.release(ACCOUNT, "ABC123", null)).isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(connector.release(ACCOUNT, "", null)).isEqualTo(new SupplierAnswer.Refused(null));
        assertThat(connector.release(AmadeusServer.account(Map.of("password", "")), "ABC123", null))
                .isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(server.requests).hasSize(1);
    }

    private static String pnr(String locator, String extra) {
        return "<PNR_Reply><pnrHeader><reservationInfo><reservation><controlNumber>" + locator + "</controlNumber>"
                + "</reservation></reservationInfo></pnrHeader>" + extra + "</PNR_Reply>";
    }
}
