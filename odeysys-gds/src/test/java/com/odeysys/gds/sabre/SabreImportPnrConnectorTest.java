package com.odeysys.gds.sabre;

import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.importpnr.model.ImportedPnr;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;

import static com.odeysys.gds.sabre.SabreServer.ACCOUNT;
import static com.odeysys.gds.sabre.SabreServer.resource;
import static org.assertj.core.api.Assertions.assertThat;

class SabreImportPnrConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String RECORD = resource("reservation.xml");

    private final SabreServer server = new SabreServer();
    private final SabreImportPnrConnector connector = new SabreImportPnrConnector(new SabreClient(server), JSON);

    @AfterEach
    void everySessionIsClosed() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    private ImportedPnr retrieved(String xml) {
        server.reset(xml);
        return ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABCDEF")).pnr();
    }

    @Test
    void readsTheReservation() {
        ImportedPnr pnr = retrieved(RECORD);

        assertThat(server.requests).singleElement().satisfies(xml -> assertThat(xml)
                .contains("<Locator>ABCDEF</Locator>", "<SubjectArea>PRICE_QUOTE</SubjectArea>"));
        assertThat(pnr.supplierPnr()).isEqualTo("ABCDEF");
        assertThat(pnr.airlinePnr()).isEqualTo("MSLOC1");
        assertThat(pnr.officeId()).isEqualTo("HOLD");
        assertThat(pnr.recordLocator()).isNull();
        assertThat(pnr.ticketed()).isFalse();
        // The married flights are one journey; the surface part is none.
        assertThat(pnr.journeys()).containsExactly(
                new ImportedPnr.Journey("CAI", "DXB", LocalDate.of(2027, 1, 10), "ECONOMY"),
                new ImportedPnr.Journey("AUH", "CAI", LocalDate.of(2027, 1, 20), "BUSINESS"));
        ImportedPnr.Passenger jane = pnr.passengers().getFirst();
        assertThat(jane).isEqualTo(new ImportedPnr.Passenger(PaxType.ADT, "MRS", "JANE", "DOE", true,
                LocalDate.of(1991, 2, 1), jane.age(), true, null, "jane@example.com", "01000000000", "A1234567",
                LocalDate.of(2031, 1, 1), "EG"));
        ImportedPnr.Passenger john = pnr.passengers().get(1);
        assertThat(List.of(john.title(), john.firstName(), john.passportNumber())).containsExactly("MR", "JOHN",
                "C1234567");
        assertThat(john.lead()).isFalse();
        assertThat(john.email()).isNull();
        ImportedPnr.Passenger tim = pnr.passengers().get(2);
        assertThat(tim.type()).isEqualTo(PaxType.CHD);
        assertThat(tim.age()).isEqualTo(8);
        // The infant's passport stands with its adult.
        ImportedPnr.Passenger baby = pnr.passengers().get(3);
        assertThat(baby.type()).isEqualTo(PaxType.INF);
        assertThat(baby.assignedTo()).isEqualTo(1);
        assertThat(baby.passportNumber()).isEqualTo("B7654321");
        assertThat(baby.birthDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(baby.female()).isFalse();

        SabrePnr state = JSON.readValue(pnr.state(), SabrePnr.class);
        assertThat(state.quotes()).containsExactly("1", "2");
        assertThat(state.segments()).extracting(SabrePnr.Segment::sequence).containsExactly("1", "2", "4");
        assertThat(state.segments()).extracting(SabrePnr.Segment::flightMinutes).containsExactly(80, 240, 120);
        assertThat(state.segments().get(1).operatingCarrier()).isEqualTo("RJ");
    }

    @Test
    void aTicketMakesItTicketedUnlessItWasVoided() {
        String request = "<r:OpenReservationElements><o:OpenReservationElement type=\"SRVC\"><o:ServiceRequest code="
                + "\"TKNE\"/><o:SegmentAssociation Id=\"%s\"/></o:OpenReservationElement>";
        assertThat(retrieved(RECORD.replace("<r:OpenReservationElements>", request.formatted("14"))).ticketed())
                .isTrue();
        assertThat(retrieved(RECORD.replace("<r:OpenReservationElements>", request.formatted("99"))).ticketed())
                .isFalse();
        String issued = "<r:TicketDetails><r:TransactionIndicator>TE</r:TransactionIndicator><r:TicketNumber>0771"
                + "</r:TicketNumber></r:TicketDetails>";
        assertThat(retrieved(RECORD.replace("<r:FutureTicketing/>", issued)).ticketed()).isTrue();
        assertThat(retrieved(RECORD.replace("<r:FutureTicketing/>", issued + issued.replace("TE", "TV"))).ticketed())
                .isFalse();
        // A ticketing line that does not say what it is counts as a ticket.
        assertThat(retrieved(RECORD.replace("<r:FutureTicketing/>", "<r:TicketDetails><r:TicketNumber>0771"
                + "</r:TicketNumber></r:TicketDetails>")).ticketed()).isTrue();
    }

    @Test
    void whatSabreCannotGive() {
        server.reset(SabreServer.fault("soap-env:Client", "RECORD LOCATOR INVALID"));
        assertThat(connector.retrieve(ACCOUNT, "X")).isEqualTo(new Retrieval.Failed("RECORD LOCATOR INVALID"));
        server.reset(SabreServer.envelope("<E:GetReservationRS xmlns:E=\"e\"><E:Errors><E:Error><E:Message>PNR not "
                + "found</E:Message></E:Error></E:Errors></E:GetReservationRS>"));
        assertThat(connector.retrieve(ACCOUNT, "X")).isEqualTo(new Retrieval.Failed("PNR not found"));
        server.reset(new ResourceAccessException("timeout"));
        assertThat(connector.retrieve(ACCOUNT, "X"))
                .isEqualTo(new Retrieval.Failed(SabreImportPnrConnector.MSG_NO_RESPONSE));
        server.reset(RECORD.replace("2027-01-10T08:00:00", "soon"));
        assertThat(connector.retrieve(ACCOUNT, "X")).isEqualTo(new Retrieval.Failed(null));
        assertThat(retrieved(RECORD.replaceAll("(?s)<r:Segments>.*</r:Segments>", "")).journeys()).isEmpty();
    }

    @Test
    void namesAndTitles() {
        assertThat(SabrePnrReader.name("ANNA MARIA MISS", "X")).isEqualTo(new SabrePnrReader.Name("MISS",
                "ANNA MARIA", "X"));
        assertThat(SabrePnrReader.name("TIMMASTER", "X")).isEqualTo(new SabrePnrReader.Name("MSTR", "TIM", "X"));
        assertThat(SabrePnrReader.name("JANEMRS", "X").first()).isEqualTo("JANE");
        assertThat(SabrePnrReader.name("MARY ANN", "X")).isEqualTo(new SabrePnrReader.Name("", "MARY ANN", "X"));
        assertThat(SabrePnrReader.name("ALEXANDR", "X").first()).isEqualTo("ALEXANDR");
    }

    @Test
    void servesSabreOnlyAndIsOffByDefault() {
        assertThat(connector.supports("sabre")).isTrue();
        assertThat(List.of("Galileo", "Amadeus", "AirBlue")).noneMatch(connector::supports);
        ConditionalOnProperty condition = SabreImportPnrConnector.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(condition.name()).containsExactly("odeysys.gds.import.enabled");
        assertThat(condition.matchIfMissing()).isFalse();
    }
}
