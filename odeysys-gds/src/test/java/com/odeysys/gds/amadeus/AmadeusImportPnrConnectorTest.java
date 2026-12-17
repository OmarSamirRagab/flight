package com.odeysys.gds.amadeus;

import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.importpnr.model.ImportedPnr;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.odeysys.gds.amadeus.AmadeusServer.ACCOUNT;
import static com.odeysys.gds.amadeus.AmadeusServer.resource;
import static org.assertj.core.api.Assertions.assertThat;

class AmadeusImportPnrConnectorTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String RECORD = resource("reservation.xml");

    private final AmadeusServer server = new AmadeusServer();
    private final AmadeusImportPnrConnector connector = connector(server);

    static AmadeusImportPnrConnector connector(AmadeusServer server) {
        return new AmadeusImportPnrConnector(new AmadeusClient(server), JSON);
    }

    @AfterEach
    void everySessionIsSignedOut() {
        assertThat(server.closed).isEqualTo(server.opened);
        assertThat(server.answers).isEmpty();
    }

    private ImportedPnr retrieved(String xml) {
        server.reset(xml);
        return ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABC123")).pnr();
    }

    @Test
    void isOffByDefault() {
        ConditionalOnProperty condition = AmadeusImportPnrConnector.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(condition.name()).containsExactly("odeysys.gds.import.enabled");
        assertThat(condition.havingValue()).isEqualTo("true");
        assertThat(connector.supports("AMADEUS")).isTrue();
        assertThat(connector.supports("Galileo")).isFalse();
    }

    @Test
    void readsThePnrWithoutASession() {
        ImportedPnr pnr = retrieved(RECORD);

        assertThat(server.opened).isZero();
        assertThat(server.actions).containsExactly("http://webservices.amadeus.com/PNR_Retrieve");
        assertThat(server.requests.getFirst()).contains("<controlNumber>ABC123</controlNumber>");
        assertThat(pnr.supplierPnr()).isEqualTo("ABC123");
        assertThat(pnr.airlinePnr()).isEqualTo("XYZ789");
        assertThat(pnr.officeId()).isEqualTo("CAIEG2100");
        assertThat(pnr.recordLocator()).isNull();
        assertThat(pnr.ticketed()).isFalse();
        assertThat(pnr.journeys()).containsExactly(
                new ImportedPnr.Journey("CAI", "DXB", LocalDate.of(2027, 1, 20), "ECONOMY"),
                new ImportedPnr.Journey("DXB", "CAI", LocalDate.of(2027, 1, 27), "ECONOMY"));
        assertThat(pnr.passengers()).extracting(ImportedPnr.Passenger::type)
                .containsExactly(PaxType.ADT, PaxType.ADT, PaxType.CHD, PaxType.INF);
        ImportedPnr.Passenger jane = pnr.passengers().getFirst();
        assertThat(jane).isEqualTo(new ImportedPnr.Passenger(PaxType.ADT, "MRS", "JANE", "DOE", true,
                LocalDate.of(1991, 2, 1), jane.age(), true, null, "jane@example.com", "201000000000", "A1234567",
                LocalDate.of(2031, 1, 1), "EGY"));
        ImportedPnr.Passenger john = pnr.passengers().get(1);
        assertThat(List.of(john.title(), john.firstName(), String.valueOf(john.lead()), String.valueOf(john.email())))
                .containsExactly("MR", "JOHN", "false", "null");
        assertThat(john.birthDate()).isNull();
        ImportedPnr.Passenger tim = pnr.passengers().get(2);
        assertThat(List.of(tim.title(), tim.firstName(), tim.passportNumber())).containsExactly("MSTR", "TIM",
                "C1111111");
        assertThat(tim.female()).isFalse();
        assertThat(tim.birthDate()).isEqualTo(LocalDate.of(2018, 5, 15));
        // The infant written with its adult brings the date of birth.
        ImportedPnr.Passenger baby = pnr.passengers().get(3);
        assertThat(List.of(baby.title(), baby.firstName(), baby.lastName())).containsExactly("Infant", "BABY", "DOE");
        assertThat(baby.assignedTo()).isEqualTo(1);
        assertThat(baby.birthDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(baby.female()).isTrue();
        assertThat(baby.age()).isGreaterThanOrEqualTo(1);
        assertThat(pnr.toString()).doesNotContain("JANE", "A1234567");

        AmadeusPnr state = JSON.readValue(pnr.state(), AmadeusPnr.class);
        assertThat(state.locator()).isEqualTo("ABC123");
        assertThat(state.travelers()).extracting(AmadeusPnr.Traveler::tattoo).containsExactly("2", "3", "4", "2");
        assertThat(state.segments().getFirst()).isEqualTo(new AmadeusPnr.Segment("1", "", "MS", "910", "CAI", "DXB",
                LocalDateTime.of(2027, 1, 20, 8, 30), LocalDateTime.of(2027, 1, 20, 11, 30), "Y", "ECONOMY", "HK",
                "MS"));
        assertThat(state.sameAs(AmadeusPnrReader.read(AmadeusPnrReply.reply(
                com.odeysys.gds.SoapXml.parse(RECORD.getBytes()).orElseThrow()).orElseThrow()).orElseThrow())).isTrue();
    }

    @Test
    void connectedFlightsAreOneJourney() {
        String connected = RECORD.replace("<dataElementsMaster>", "<segmentGroupingInfo><groupingCode>CNX</groupingCode>"
                + "<marriageDetail><tatooNum>1</tatooNum></marriageDetail><marriageDetail><tatooNum>2</tatooNum>"
                + "</marriageDetail></segmentGroupingInfo><dataElementsMaster>");
        ImportedPnr pnr = retrieved(connected);
        assertThat(pnr.journeys()).containsExactly(
                new ImportedPnr.Journey("CAI", "CAI", LocalDate.of(2027, 1, 20), "ECONOMY"));
    }

    @Test
    void anInfantOfItsOwnAndOtherTypes() {
        String separate = RECORD.replace("<passenger><firstName>BABY</firstName><type>INF</type></passenger>"
                + "</travellerInformation>\n      <dateOfBirth><dateAndTimeDetails><date>01032026</date>"
                + "</dateAndTimeDetails></dateOfBirth>\n    </passengerData>", "</travellerInformation>\n    "
                + "</passengerData><passengerData><travellerInformation><traveller><surname>DOE</surname></traveller>"
                + "<passenger><firstName>BABY</firstName><type>INF</type></passenger></travellerInformation>"
                + "<dateOfBirth><dateAndTimeDetails><date>01MAR26</date></dateAndTimeDetails></dateOfBirth>"
                + "</passengerData>").replace("<type>CHD</type>", "<type>C08</type>");
        assertThat(separate).contains("<passenger><firstName>BABY</firstName><type>INF</type></passenger>"
                + "</travellerInformation><dateOfBirth>");
        ImportedPnr pnr = retrieved(separate);
        assertThat(pnr.passengers()).extracting(ImportedPnr.Passenger::type)
                .containsExactly(PaxType.ADT, PaxType.ADT, PaxType.CHD, PaxType.INF);
        assertThat(pnr.passengers().get(3).birthDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(pnr.passengers().get(3).assignedTo()).isEqualTo(1);
    }

    @Test
    void aTicketForOneOfTheFlightsMarksItTicketed() {
        String ticketed = RECORD.replace("  </dataElementsMaster>", "<dataElementsIndiv><elementManagementData>"
                + "<segmentName>FA</segmentName></elementManagementData><otherDataFreetext><longFreetext>PAX "
                + "077-1234567890/ETMS/EGP1000/20DEC26/CAIEG2100/00000000</longFreetext></otherDataFreetext>"
                + "<referenceForDataElement><reference><qualifier>PT</qualifier><number>2</number></reference>"
                + "<reference><qualifier>ST</qualifier><number>1</number></reference></referenceForDataElement>"
                + "</dataElementsIndiv></dataElementsMaster>");
        assertThat(retrieved(ticketed).ticketed()).isTrue();
    }

    @Test
    void unconfirmedFlightsAreRefused() {
        server.reset(RECORD.replaceFirst("<status>HK</status></relatedProduct>", "<status>UC</status></relatedProduct>"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123"))
                .isEqualTo(new Retrieval.Failed(AmadeusPnrReader.MSG_UNCONFIRMED));
    }

    @Test
    void aDocumentForNobodyIsRefused() {
        server.reset(RECORD.replace("01FEB91/F/01JAN31/DOE/JANE", "01FEB91/F/01JAN31/DOE/JOAN"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123")).isInstanceOf(Retrieval.Failed.class);
        server.reset(RECORD.replace("15MAY18/M/01JAN30/DOE/TIM", "16MAY18/M/01JAN30/DOE/TIM"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123")).isEqualTo(new Retrieval.Failed(AmadeusPnrReader.MSG_MISMATCH
                + " DOE/TIM: Date of birth mismatch between the SSR DOCS and the ticket."));
    }

    @Test
    void whatCannotBeReadFails() {
        server.reset(AmadeusServer.fault("soap:Server", "284|Application|SECURED PNR"),
                new ResourceAccessException("t"), AmadeusServer.envelope("<PNR_Reply><generalErrorInfo>"
                        + "<errorOrWarningCodeDetails><errorDetails><errorCode>284</errorCode><errorCategory>EC"
                        + "</errorCategory></errorDetails></errorOrWarningCodeDetails><errorWarningDescription>"
                        + "<freeText>SECURED PNR</freeText></errorWarningDescription></generalErrorInfo></PNR_Reply>"),
                RECORD.replace("ABC123", "OTHER1"), AmadeusServer.envelope("<Other/>"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123"))
                .isEqualTo(new Retrieval.Failed("284|Application|SECURED PNR"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123"))
                .isEqualTo(new Retrieval.Failed(AmadeusImportPnrConnector.MSG_NO_RESPONSE));
        assertThat(connector.retrieve(ACCOUNT, "ABC123")).isEqualTo(new Retrieval.Failed("SECURED PNR"));
        assertThat(connector.retrieve(ACCOUNT, "ABC123"))
                .isEqualTo(new Retrieval.Failed(AmadeusImportPnrConnector.MSG_NO_RESPONSE));
        assertThat(connector.retrieve(ACCOUNT, "ABC123"))
                .isEqualTo(new Retrieval.Failed(AmadeusImportPnrConnector.MSG_NO_RESPONSE));
        assertThat(connector.retrieve(AmadeusServer.account(Map.of("WSAP", "")), "ABC123"))
                .isInstanceOf(Retrieval.Failed.class);
    }

    @Test
    void titles() {
        assertThat(AmadeusPnrReader.name("ANNA MARIA MISS", "x")).isEqualTo(new AmadeusPnrReader.Name("MISS",
                "ANNA MARIA", "X"));
        assertThat(AmadeusPnrReader.name("JANEMRS", "X").first()).isEqualTo("JANE");
        assertThat(AmadeusPnrReader.name("MARY ANN", "X")).isEqualTo(new AmadeusPnrReader.Name("", "MARY ANN", "X"));
        assertThat(AmadeusPnrReader.cabin("W")).isEqualTo("PREMIUM ECONOMY");
        assertThat(AmadeusPnrReader.date("15MAR21")).isEqualTo(LocalDate.of(2021, 3, 15));
        assertThat(AmadeusPnrReader.date("150321")).isEqualTo(LocalDate.of(2021, 3, 15));
        assertThat(AmadeusPnrReader.date("x")).isNull();
    }
}
