package com.odeysys.gds.sabre;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.sabre.SabreServer.ACCOUNT;
import static com.odeysys.gds.sabre.SabreServer.done;
import static com.odeysys.gds.sabre.SabreServer.fault;
import static com.odeysys.gds.sabre.SabreServer.refused;
import static org.assertj.core.api.Assertions.assertThat;

class SabreRecordConnectorTest {

    private static final String RECORD = SabreServer.envelope("<r:GetReservationRS xmlns:r=\"http://webservices.sabre"
            + ".com/pnrbuilder/v1_19\"><r:Reservation><r:BookingDetails><r:RecordLocator>ABCDEF</r:RecordLocator>"
            + "</r:BookingDetails><r:OpenReservationElements>%s</r:OpenReservationElements></r:Reservation>"
            + "</r:GetReservationRS>");
    private static final RuntimeException TIMEOUT =
            new ResourceAccessException("t", new SocketTimeoutException("Read timed out"));

    private final SabreServer server = new SabreServer();
    private final SabreRecordConnector connector = new SabreRecordConnector(new SabreClient(server));

    @AfterEach
    void everySessionIsClosed() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    private static String ssr(String text) {
        return "<o:OpenReservationElement xmlns:o=\"http://services.sabre.com/res/or/v1_14\"><o:ServiceRequest>"
                + "<o:FullText>" + text + "</o:FullText></o:ServiceRequest></o:OpenReservationElement>";
    }

    @Test
    void theTimeLimitIsTheAirlinesMessage() {
        server.reset(RECORD.formatted(ssr("CTCM 0100") + ssr("ADTK 1S TO MS BY 20DEC")));
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF"))
                .contains(new TimeLimitResponse(null, null, "ADTK 1S TO MS BY 20DEC"));
        assertThat(server.requests.getFirst()).contains("<Locator>ABCDEF</Locator>");
        server.reset(RECORD.formatted(ssr("CTCM 0100")));
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF")).contains(new TimeLimitResponse(null, null, "CTCM 0100"));
        server.reset(RECORD.formatted(""));
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF")).contains(TimeLimitResponse.NONE);
    }

    @Test
    void aRecordThatCannotBeReadHasNoTimeLimit() {
        server.reset(fault("soap-env:Client", "PNR NOT FOUND"));
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF")).isEmpty();
        server.reset(TIMEOUT);
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF")).isEmpty();
        server.reset(SabreServer.envelope("<Errors/>"));
        assertThat(connector.timeLimit(ACCOUNT, "ABCDEF")).isEmpty();
        assertThat(connector.timeLimit(ACCOUNT, null)).isEmpty();
        assertThat(connector.timeLimit(SabreServer.account(Map.of("IPCC", "")), "ABCDEF")).isEmpty();
    }

    @Test
    void releaseCancelsEverySegmentAndKeepsIt() {
        server.reset(RECORD.formatted(""), done("OTA_CancelRS"), done("EndTransactionRS"));
        assertThat(connector.release(ACCOUNT, "abcdef", null)).isEqualTo(new SupplierAnswer.Voided(List.of()));
        assertThat(server.requests).hasSize(3);
        assertThat(server.requests.get(1)).contains("<ns:OTA_CancelRQ", "<ns:Segment Type=\"entire\"/>",
                "<mes:Action>CancelPNRLLSRQ</mes:Action>");
        assertThat(server.requests.get(2)).contains("<ns:EndTransaction Ind=\"true\"/>");
    }

    @Test
    void beforeTheEndTransactionNothingIsCancelled() {
        server.reset(fault("soap-env:Client", "PNR NOT FOUND"));
        assertThat(connector.release(ACCOUNT, "ABCDEF", null)).isEqualTo(new SupplierAnswer.Refused("PNR NOT FOUND"));
        server.reset(RECORD.formatted(""));
        assertThat(connector.release(ACCOUNT, "OTHER1", null)).isEqualTo(new SupplierAnswer.Refused(null));
        assertThat(server.requests).hasSize(1);
        server.reset(RECORD.formatted(""), refused("OTA_CancelRS", "NO ITIN"));
        assertThat(connector.release(ACCOUNT, "ABCDEF", null)).isEqualTo(new SupplierAnswer.Refused("NO ITIN"));
        server.reset(RECORD.formatted(""), TIMEOUT);
        assertThat(connector.release(ACCOUNT, "ABCDEF", null)).isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(connector.release(ACCOUNT, " ", null)).isEqualTo(new SupplierAnswer.Refused(null));
    }

    @Test
    void onlyTheEndTransactionCanLeaveItOpen() {
        server.reset(RECORD.formatted(""), done("OTA_CancelRS"), refused("EndTransactionRS", "SIMULTANEOUS CHANGES"));
        assertThat(connector.release(ACCOUNT, "ABCDEF", null))
                .isEqualTo(new SupplierAnswer.Refused("SIMULTANEOUS CHANGES"));
        for (Object answer : List.of(TIMEOUT, SabreServer.result("E", "Incomplete", ""), "x")) {
            server.reset(RECORD.formatted(""), done("OTA_CancelRS"), answer);
            assertThat(connector.release(ACCOUNT, "ABCDEF", null)).isInstanceOf(SupplierAnswer.Unknown.class);
            assertThat(server.requests).hasSize(3);
        }
    }

    @Test
    void servesSabreOnly() {
        assertThat(connector.supports("SABRE")).isTrue();
        assertThat(List.of("Galileo", "Amadeus", "AirBlue")).noneMatch(connector::supports);
    }
}
