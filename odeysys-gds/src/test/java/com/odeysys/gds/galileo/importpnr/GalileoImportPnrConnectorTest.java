package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapXml;
import com.odeysys.gds.galileo.GalileoSoap;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GalileoImportPnrConnectorTest {

    static final SupplierAccount ACCOUNT = new SupplierAccount(1, "Galileo", 1, 42, "GAL", "USD", 0, 1, 1,
            Map.of("endpoint_URL", "https://uapi.example/uAPI/", "UniversalRecordServiceType",
                    "UniversalRecordService", "ServiceType", "AirService", "userName", "u", "password", "p", "PCC",
                    "66DQ", "targetBranch", "P1", "display_name", "Gal"));
    private static final PriceRequest REQUEST = new PriceRequest("EGP", new BigDecimal("50"), null);

    private final GalileoSoap soap = mock(GalileoSoap.class);
    private final GalileoImportPnrConnector connector = connector(soap);

    private static GalileoImportPnrConnector connector(GalileoSoap soap) {
        GalileoUapi uapi = new GalileoUapi(soap);
        return new GalileoImportPnrConnector(uapi, new GalileoPnrTicketing(uapi, 0), JsonMapper.builder().build());
    }

    static String resource(String name) {
        try (InputStream in = GalileoImportPnrConnectorTest.class.getResourceAsStream("/galileo/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] fault(String text) {
        return ("<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body><S:Fault><faultcode>Server"
                + "</faultcode><faultstring>" + text + "</faultstring></S:Fault></S:Body></S:Envelope>").getBytes();
    }

    private void record(String xml) {
        when(soap.post(any(), eq("UniversalRecordService"), any())).thenReturn(xml.getBytes(StandardCharsets.UTF_8));
    }

    private void pricing(String xml) {
        when(soap.post(any(), eq("AirService"), any())).thenReturn(xml.getBytes(StandardCharsets.UTF_8));
    }

    private ImportedPnr retrieved(String xml) {
        record(xml);
        return ((Retrieval.Found) connector.retrieve(ACCOUNT, "ABC123")).pnr();
    }

    @Test
    void readsTheRecord() {
        ImportedPnr pnr = retrieved(resource("import-record.xml"));

        assertThat(pnr.supplierPnr()).isEqualTo("ABC123");
        assertThat(pnr.airlinePnr()).isEqualTo("MSLOC1");
        assertThat(pnr.officeId()).isEqualTo("66DQ");
        assertThat(pnr.recordLocator()).isEqualTo("UR1234");
        assertThat(pnr.reservationLocator()).isEqualTo("AR9999");
        assertThat(pnr.ticketed()).isFalse();
        assertThat(pnr.journeys()).containsExactly(
                new ImportedPnr.Journey("CAI", "DXB", LocalDate.of(2027, 1, 10), "Economy"),
                new ImportedPnr.Journey("DXB", "CAI", LocalDate.of(2027, 1, 20), "Economy"));
        assertThat(pnr.passengers()).extracting(ImportedPnr.Passenger::type)
                .containsExactly(PaxType.ADT, PaxType.ADT, PaxType.CHD, PaxType.INF);
        ImportedPnr.Passenger john = pnr.passengers().getFirst();
        assertThat(john).isEqualTo(new ImportedPnr.Passenger(PaxType.ADT, "MR", "JOHN", "DOE", false,
                LocalDate.of(1990, 1, 1), john.age(), true, null, "john@example.com", "01000000000", "A1234567",
                LocalDate.of(2030, 1, 1), "EG"));
        assertThat(john.age()).isGreaterThan(35);
        ImportedPnr.Passenger jane = pnr.passengers().get(1);
        assertThat(jane.title()).isEqualTo("MRS");
        assertThat(jane.firstName()).isEqualTo("JANE");
        assertThat(jane.female()).isTrue();
        assertThat(jane.lead()).isFalse();
        assertThat(pnr.passengers().get(2).age()).isEqualTo(8);
        // The INFT request of the second adult names the infant.
        assertThat(pnr.passengers().get(3).assignedTo()).isEqualTo(2);
        assertThat(pnr).hasToString("ImportedPnr[ABC123, " + pnr.journeys() + "]");
    }

    @Test
    void theRequestIsAReadOfThatPnrAndIsSentOnce() {
        record(resource("import-record.xml"));
        connector.retrieve(ACCOUNT, "AB\"1");

        ArgumentCaptor<GalileoSoap.Access> access = ArgumentCaptor.forClass(GalileoSoap.Access.class);
        ArgumentCaptor<String> request = ArgumentCaptor.forClass(String.class);
        verify(soap, times(1)).post(access.capture(), any(), request.capture());
        assertThat(access.getValue().url()).isEqualTo("https://uapi.example/uAPI/UniversalRecordService");
        assertThat(request.getValue()).contains("<univ:UniversalRecordImportReq AuthorizedBy=\"NjZEUQ\" TargetBranch="
                + "\"P1\"", "ProviderCode=\"1G\" ProviderLocatorCode=\"AB&quot;1\"").doesNotContain("Modify");
        assertThat(SoapXml.parse(request.getValue().getBytes())).isPresent();
    }

    @Test
    void aTicketOfAStoredFareMakesItTicketed() {
        String ticket = "<air:DocumentInfo><air:TicketInfo AirPricingInfoRef=\"%s\" Number=\"1\"/></air:DocumentInfo>"
                + "</air:AirReservation>";
        assertThat(retrieved(resource("import-record.xml").replace("</air:AirReservation>",
                ticket.formatted("api1"))).ticketed()).isTrue();
        assertThat(retrieved(resource("import-record.xml").replace("</air:AirReservation>",
                ticket.formatted("gone"))).ticketed()).isFalse();
    }

    @Test
    void whatTheRecordCannotGive() {
        record("<a><UniversalRecord LocatorCode=\"U\"/></a>");
        assertThat(((Retrieval.Found) connector.retrieve(ACCOUNT, "X")).pnr().journeys()).isEmpty();
        record("<a/>");
        assertThat(connector.retrieve(ACCOUNT, "X"))
                .isEqualTo(new Retrieval.Failed(GalileoImportPnrConnector.MSG_NO_RESPONSE));
        when(soap.post(any(), any(), any())).thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR,
                "e", fault("RECORD LOCATOR NOT FOUND"), null));
        assertThat(connector.retrieve(ACCOUNT, "X")).isEqualTo(new Retrieval.Failed("RECORD LOCATOR NOT FOUND"));
        GalileoSoap down = mock(GalileoSoap.class);
        when(down.post(any(), any(), any())).thenThrow(new ResourceAccessException("timeout"));
        assertThat(connector(down).retrieve(ACCOUNT, "X")).isEqualTo(new Retrieval.Failed(GalileoImportPnrConnector.MSG_NO_RESPONSE));
    }

    @Test
    void servesOnlyGalileoAndNeedsItsCredentials() {
        assertThat(connector.supports("galileo")).isTrue();
        assertThat(List.of("Sabre", "Amadeus", "AirBlue", "NDCGal")).noneMatch(connector::supports);
        SupplierAccount empty = new SupplierAccount(1, "Galileo", 1, 42, "GAL", "USD", 0, 1, 1, Map.of());
        assertThat(connector.retrieve(empty, "X")).isInstanceOf(Retrieval.Failed.class);
        verifyNoInteractions(soap);
    }

    @Test
    void pricesTheHeldFareAndConvertsIt() {
        ImportedPnr pnr = retrieved(resource("import-record.xml"));
        pricing(resource("price.xml"));

        Pricing.Priced priced = (Pricing.Priced) connector.price(ACCOUNT, pnr, REQUEST);

        // The first solution is a cheaper brand: the fare basis of the PNR decides.
        FlightOffer offer = priced.offer();
        assertThat(offer.price().total()).isEqualByComparingTo("17250");
        assertThat(offer.price().taxes()).isEqualByComparingTo("3250");
        assertThat(offer.price().supplierTotal()).isEqualByComparingTo("345");
        assertThat(offer.paxFares()).extracting(FlightOffer.PaxFare::type, FlightOffer.PaxFare::count,
                        f -> f.base().intValue(), f -> f.taxes().intValue())
                .containsExactly(org.assertj.core.groups.Tuple.tuple(PaxType.ADT, 2, 10000, 2000),
                        org.assertj.core.groups.Tuple.tuple(PaxType.CHD, 1, 3750, 750),
                        org.assertj.core.groups.Tuple.tuple(PaxType.INF, 1, 250, 500));
        assertThat(offer.paxFares().getFirst().taxBreakup())
                .contains(new FlightOffer.TaxItem("EG", new BigDecimal("750.00")));
        assertThat(offer.changeFee()).isEqualTo(new FlightOffer.Penalty(new BigDecimal("25.00"), false, "USD"));
        assertThat(offer.cancelFee().percent()).isTrue();
        assertThat(offer.multiCarrier()).isTrue();
        assertThat(offer.lcc()).isFalse();
        assertThat(offer.journeys()).hasSize(2);
        FlightOffer.Journey onward = offer.journeys().getFirst();
        assertThat(onward.platingCarrier()).isEqualTo("MS");
        assertThat(onward.fare().priceClassName()).isEqualTo("Classic");
        assertThat(onward.fare().fareType()).isEqualTo("Published Fare");
        assertThat(onward.fare().baggageOf(PaxType.ADT).checkIn()).isEqualTo("2P");
        assertThat(offer.journeys().get(1).fare().baggageOf(PaxType.ADT).checkIn()).isEqualTo("1P");
        assertThat(onward.segments().get(1).operatingCarrier()).isEqualTo("RJ");
        assertThat(onward.segments().getFirst().departure()).isEqualTo("2027-01-10T08:00");
        assertThat(priced.fareBases()).contains("KEGY");
        assertThat(priced.dealCode()).isNull();
        assertThat(priced.negotiated()).isFalse();
    }

    @Test
    void asksForTheBookedClassesAndEveryTraveler() {
        ImportedPnr pnr = retrieved(resource("import-record.xml"));
        pricing(resource("price.xml"));
        connector.price(ACCOUNT, pnr, REQUEST);

        ArgumentCaptor<String> request = ArgumentCaptor.forClass(String.class);
        verify(soap).post(any(), eq("AirService"), request.capture());
        String xml = request.getValue();
        assertThat(SoapXml.parse(xml.getBytes())).isPresent();
        assertThat(xml).contains("<air:AirSegment Key=\"seg1\" Group=\"0\" CabinClass=\"Economy\" Carrier=\"MS\" "
                        + "FlightNumber=\"910\" Origin=\"CAI\" Destination=\"AMM\"", "Distance=\"300\"",
                "<air:AirSegmentPricingModifiers CabinClass=\"Economy\" AirSegmentRef=\"seg3\">"
                        + "<air:PermittedBookingCodes><air:BookingCode Code=\"L\"/>",
                "Code=\"CNN\" BookingTravelerRef=\"T3\" Age=\"8\"", "Code=\"INF\" BookingTravelerRef=\"T4\" Age=\"1\"",
                "ModifierType=\"MaintainBookingCode\"");
        assertThat(xml.split("<air:Connection/>", -1)).hasSize(2);
        assertThat(xml.split("Code=\"ADT\"", -1)).hasSize(3);
    }

    @Test
    void anAmbiguousFareIsRefusedNotGuessed() {
        ImportedPnr pnr = retrieved(resource("import-record.xml").replace("KEGY", "OLD")
                .replace("USD120.00", "USD1.00"));
        pricing(resource("price.xml"));
        assertThat(connector.price(ACCOUNT, pnr, REQUEST))
                .isEqualTo(new Pricing.Failed(GalileoPnrPricing.MSG_NO_LONGER));
        // The price shown before identifies it.
        assertThat(connector.price(ACCOUNT, pnr, new PriceRequest("EGP", new BigDecimal("50"),
                new BigDecimal("17250.00")))).isInstanceOf(Pricing.Priced.class);
    }

    @Test
    void refusesAnAnswerThatDoesNotPriceEveryoneInTheAccountsCurrency() {
        ImportedPnr pnr = retrieved(resource("import-record.xml"));
        pricing(resource("price.xml").replace("Code=\"INF\"", "Code=\"INS\""));
        assertThat(connector.price(ACCOUNT, pnr, REQUEST))
                .isEqualTo(new Pricing.Failed(GalileoPnrPricing.MSG_UNREADABLE));
        pricing(resource("price.xml").replace("USD", "EUR"));
        assertThat(connector.price(ACCOUNT, pnr, REQUEST)).isInstanceOf(Pricing.Failed.class);
        when(soap.post(any(), eq("AirService"), any())).thenReturn(fault("NO VALID FARE"));
        assertThat(connector.price(ACCOUNT, pnr, REQUEST)).isEqualTo(new Pricing.Failed("NO VALID FARE"));
    }
}
