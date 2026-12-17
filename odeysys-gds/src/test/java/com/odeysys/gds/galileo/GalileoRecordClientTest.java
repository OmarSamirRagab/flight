package com.odeysys.gds.galileo;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapXml;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GalileoRecordClientTest {

    private static final String FAULT = envelope("<SOAP:Fault><faultcode>Server</faultcode>"
            + "<faultstring>RECORD LOCATOR NOT FOUND</faultstring></SOAP:Fault>");

    private final GalileoSoap soap = mock(GalileoSoap.class);
    private final GalileoRecordClient client = new GalileoRecordClient(soap);
    private final SupplierAccount account = account(Map.of("endpoint_URL", "https://uapi.example/uAPI/",
            "UniversalRecordServiceType", "UniversalRecordService ", "userName", "u", "password", "p", "PCC", "66DQ",
            "targetBranch", "P1"));

    @Test
    void readsTheLimitsOfTheLastFlightWithAFare() {
        answer(envelope("""
                <universal:UniversalRecordImportRsp><universal:UniversalRecord LocatorCode="ABC">
                <air:AirReservation><air:AirSegment Key="s1"/><air:AirSegment Key="s2"/><air:AirSegment Key="s3"/>
                <air:AirPricingInfo LatestTicketingTime="2026-12-20T23:59:00.000+02:00"
                 TrueLastDateToTicket="2026-12-19T10:00:00.000+02:00"><air:BookingInfo SegmentRef="s1"/>
                </air:AirPricingInfo><air:AirPricingInfo LatestTicketingTime="2026-12-22T01:02:03.000+02:00">
                <air:BookingInfo SegmentRef="s2"/></air:AirPricingInfo></air:AirReservation>
                <common:GeneralRemark><common:RemarkData>ADTK1G BY 21NOV</common:RemarkData></common:GeneralRemark>
                <common:GeneralRemark><common:RemarkData>SECOND</common:RemarkData></common:GeneralRemark>
                </universal:UniversalRecord></universal:UniversalRecordImportRsp>"""));

        assertThat(client.timeLimit(account, "PNR<1")).contains(
                new TimeLimitResponse("2026-12-22 01:02:03", null, "ADTK1G BY 21NOV\nSECOND"));

        ArgumentCaptor<GalileoSoap.Access> access = ArgumentCaptor.forClass(GalileoSoap.Access.class);
        ArgumentCaptor<String> request = ArgumentCaptor.forClass(String.class);
        verify(soap).post(access.capture(), eq("UniversalRecordService"), request.capture());
        assertThat(access.getValue().url()).isEqualTo("https://uapi.example/uAPI/UniversalRecordService");
        assertThat(access.getValue()).hasToString("Access[url=https://uapi.example/uAPI/UniversalRecordService]");
        assertThat(request.getValue()).contains("ProviderLocatorCode=\"PNR&lt;1\"", "AuthorizedBy=\"NjZEUQ\"",
                "TargetBranch=\"P1\"");
        assertThat(SoapXml.parse(request.getValue().getBytes(StandardCharsets.UTF_8))).isPresent();
    }

    @Test
    void noTimeLimitOnAFaultAnUnreadableAnswerOrAFailedCall() {
        answer(FAULT);
        assertThat(client.timeLimit(account, "P")).isEmpty();
        answer("not xml");
        assertThat(client.timeLimit(account, "P")).isEmpty();
        when(soap.post(any(), any(), any())).thenThrow(new ResourceAccessException("down"));
        assertThat(client.timeLimit(account, "P")).isEmpty();
    }

    @Test
    void aCancelledRecordIsReleased() {
        answer(cancelled("<universal:ProviderReservationStatus Cancelled=\"true\"/>"));
        assertThat(client.release(account, "UR1")).isEqualTo(new SupplierAnswer.Voided(List.of()));
        answer(cancelled("<universal:ProviderReservationStatus><universal:CancelInfo Code=\"1\">"
                + "ITIN CHANGE - FILED FARES CANCELLED</universal:CancelInfo></universal:ProviderReservationStatus>"));
        assertThat(client.release(account, "UR1")).isInstanceOf(SupplierAnswer.Voided.class);
    }

    @Test
    void aRefusalKeepsGalileosText() {
        answer(cancelled("<universal:ProviderReservationStatus Cancelled=\"false\"><universal:CancelInfo>TICKETED"
                + "</universal:CancelInfo></universal:ProviderReservationStatus>"));
        assertThat(client.release(account, "UR1")).isEqualTo(new SupplierAnswer.Refused("TICKETED"));
        when(soap.post(any(), any(), any())).thenThrow(HttpServerErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "", null, FAULT.getBytes(StandardCharsets.UTF_8), null));
        assertThat(client.release(account, "UR1")).isEqualTo(new SupplierAnswer.Refused("RECORD LOCATOR NOT FOUND"));
    }

    @Test
    void aLostAnswerIsUnknownAndNotSentAgain() {
        when(soap.post(any(), any(), any())).thenThrow(new ResourceAccessException("I/O",
                new SocketTimeoutException("Read timed out")));
        assertThat(client.release(account, "UR1")).isInstanceOf(SupplierAnswer.Unknown.class);
        verify(soap, times(1)).post(any(), any(), any());
        assertThat(GalileoRecordClient.released(Optional.empty())).isInstanceOf(SupplierAnswer.Unknown.class);
    }

    @Test
    void aCallNeverSentIsRefused() {
        when(soap.post(any(), any(), any())).thenThrow(new ResourceAccessException("I/O", new ConnectException()));
        assertThat(client.release(account, "UR1")).isInstanceOf(SupplierAnswer.Refused.class);
    }

    @Test
    void anIncompleteCredentialCallsNothing() {
        assertThat(client.release(account(Map.of("PCC", "X")), "UR1")).isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(client.timeLimit(account(Map.of("PCC", "X")), "P")).isEmpty();
        verifyNoInteractions(soap);
    }

    @Test
    void servesGalileoOnlyAndNeedsTheRecordLocator() {
        assertThat(client.supports("GALILEO")).isTrue();
        assertThat(client.supports("NDCGal")).isFalse();
        assertThat(client.release(account, "SP1", " ")).isEqualTo(new SupplierAnswer.Refused(null));
        verifyNoInteractions(soap);
    }

    @Test
    void aDocumentTypeIsRefused() {
        assertThat(SoapXml.parse("<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///c:/x\">]><a>&x;</a>"
                .getBytes(StandardCharsets.UTF_8))).isEmpty();
    }

    private void answer(String xml) {
        when(soap.post(any(), any(), any())).thenReturn(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static String cancelled(String status) {
        return envelope("<universal:UniversalRecordCancelRsp>" + status + "</universal:UniversalRecordCancelRsp>");
    }

    private static String envelope(String body) {
        return "<SOAP:Envelope xmlns:SOAP=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "xmlns:universal=\"http://www.travelport.com/schema/universal_v44_0\" "
                + "xmlns:air=\"http://www.travelport.com/schema/air_v44_0\" "
                + "xmlns:common=\"http://www.travelport.com/schema/common_v44_0\"><SOAP:Body>" + body
                + "</SOAP:Body></SOAP:Envelope>";
    }

    private static SupplierAccount account(Map<String, String> credentials) {
        return new SupplierAccount(1, "Galileo", 1, 42, "GAL", "EGP", 0, 1000, 1000, credentials);
    }
}
