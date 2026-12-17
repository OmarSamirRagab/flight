package com.odeysys.portal.booking.service;

import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.service.ImportPnrPayService;
import com.odeysys.common.importpnr.service.ImportPnrService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayRequest;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.booking.dto.FareConfirmationResponse;
import com.odeysys.portal.booking.dto.ImportPnrResponse;
import com.odeysys.portal.booking.dto.PayImportPnrRequest;
import com.odeysys.portal.booking.dto.SearchPnrRequest;
import com.odeysys.portal.financial.service.PaymentModePolicy;
import com.odeysys.portal.flight.service.FlightLookupService;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.SearchResponseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportPnrPortalServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final PortalSessionUser USER = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .branchCode("BR1").agentId("11").branchId("12").agencyCurrency("EGP").countryId("67").bookingFrom(1)
            .roundUpStatus(1).actualDecimalCount(2).importPnr(true).build();
    private static final PortalSessionUser NOT_ALLOWED = PortalSessionUser.builder().userId(7).agencyCode("AGN1")
            .agentId("11").branchId("12").build();

    private final ImportPnrService imports = mock(ImportPnrService.class);
    private final FlightLookupService lookups = mock(FlightLookupService.class);
    private final ImportPnrPayService payments = mock(ImportPnrPayService.class);
    private final PaymentModePolicy paymentModes = mock(PaymentModePolicy.class);
    private final BookingPaymentPortalService bookingPayment = mock(BookingPaymentPortalService.class);
    private final HoldBookingPortalService holdBooking = mock(HoldBookingPortalService.class);
    private final ImportPnrPortalService service = new ImportPnrPortalService(imports, payments,
            new SearchResponseMapper(JSON, lookups), paymentModes, bookingPayment, holdBooking);

    static ImportPnrSession session(String total, boolean rechecked) {
        LocalDateTime departure = LocalDateTime.of(2027, 1, 10, 8, 0);
        BigDecimal amount = new BigDecimal(total);
        FlightOffer offer = new FlightOffer("Galileo", null, 42, "Gal", List.of(new FlightOffer.Journey("CAI", "DXB",
                0, "Economy", "MS", List.of(new FlightOffer.Segment("CAI", "DXB", departure, departure.plusHours(4),
                "", "", 240, "MS", "910", "MS", null, "738", new FlightOffer.SegmentFare("Economy", "K", "K"))),
                new FlightOffer.JourneyFare("Classic", "Published Fare", null, List.of()))),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 1, amount, BigDecimal.ZERO)),
                new FlightOffer.Price(amount, BigDecimal.ZERO, amount, "EGP", amount, "EGP", BigDecimal.ONE), null,
                null, false, false, null, null);
        ImportedPnr pnr = new ImportedPnr("ABC123", "MSLOC", "66DQ", "UR1", "AR1", true, List.of(
                new ImportedPnr.Passenger(PaxType.ADT, "Mr", "JOHN", "DOE", false, LocalDate.of(1990, 1, 1), 36, true,
                        null, null, null, "A1", null, "EG"),
                new ImportedPnr.Passenger(PaxType.CHD, "DR", "TIM", "DOE", null, null, 8, false, null, null, null,
                        "A2", null, "EG")),
                List.of(new ImportedPnr.Journey("CAI", "DXB", departure.toLocalDate(), "Economy")), "{}");
        return new ImportPnrSession(pnr, new ConfirmedFlight(7, "AGN1", TripType.ONE_WAY, false, "c", BigDecimal.ZERO,
                new FlightSearchQuery(TripType.ONE_WAY, List.of(new FlightSearchQuery.Leg("CAI", "DXB",
                        departure.toLocalDate(), "Economy", List.of())), 1, 0, 0), offer, null, null,
                ConfirmedOfferFlags.NONE, false, Instant.EPOCH), "{}", rechecked);
    }

    @BeforeEach
    void setUp() {
        when(lookups.airportNames(any())).thenReturn(Map.of());
        when(lookups.airlineNames(any())).thenReturn(Map.of("MS", "EgyptAir"));
    }

    @Test
    void anAgencyWithoutImportPnrIsRefused() {
        assertThatThrownBy(() -> service.search(NOT_ALLOWED, new SearchPnrRequest("ABC123", 42)))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        assertThatThrownBy(() -> service.pay(NOT_ALLOWED, "T", request(2), "s"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        verifyNoInteractions(imports, payments);
    }

    @Test
    void aPnrAndAPccAreRequired() {
        assertThatThrownBy(() -> service.search(USER, null)).isInstanceOf(BadRequestException.class)
                .hasMessage(ImportPnrPortalService.MSG_PNR_REQUIRED);
        assertThatThrownBy(() -> service.search(USER, new SearchPnrRequest("ABC123", null)))
                .isInstanceOf(BadRequestException.class).hasMessage(ImportPnrPortalService.MSG_PCC_REQUIRED);
    }

    @Test
    void theAnswerIsASearchResultWithThePassengersAndTheToken() {
        when(imports.search(FlightSearchPortalService.searcher(USER), "BR1", "ABC123", 42))
                .thenReturn(new ImportPnrService.Imported("TOK", session("10000", false)));

        ImportPnrResponse response = service.search(USER, new SearchPnrRequest("ABC123", 42));

        JsonNode json = JSON.readTree(JSON.writeValueAsString(response));
        assertThat(json.propertyNames()).containsExactly("segments", "journeys", "priceClasses", "baggageDetails",
                "offers", "tripType", "passengerList", "token", "ticketedPnr");
        assertThat(json.get("tripType").asString()).isEqualTo("OneWay");
        assertThat(json.get("token").asString()).isEqualTo("TOK");
        assertThat(json.get("ticketedPnr").asBoolean()).isTrue();
        assertThat(json.get("passengerList").toString()).isEqualTo("[{\"title\":\"MR\",\"name\":{\"first\":\"JOHN\","
                + "\"middle\":null,\"last\":\"DOE\"},\"birthDate\":\"1990-01-01\",\"passengerTypeCode\":\"ADT\","
                + "\"age\":36},{\"title\":null,\"name\":{\"first\":\"TIM\",\"middle\":null,\"last\":\"DOE\"},"
                + "\"birthDate\":null,\"passengerTypeCode\":\"CHD\",\"age\":8}]");
        JsonNode offer = json.get("offers").values().iterator().next();
        assertThat(offer.get("priceDetails").get("totalOfferAmount").get("amount").decimalValue())
                .isEqualByComparingTo("10000");
        assertThat(offer.get("properties").get("supplierName").asString()).isEqualTo("Galileo");
    }

    @Test
    void pricingAnswersTheSupplierFaresAndTheOfferOnlyWhenItChanged() {
        when(imports.recheck(FlightSearchPortalService.searcher(USER), "TOK")).thenReturn(
                new ImportPnrService.Recheck(new BigDecimal("10000"), session("10000", true)));
        assertThat(JSON.writeValueAsString(service.pricing(USER, " TOK ", 0))).isEqualTo(
                "{\"oldPrice\":{\"amount\":10000.00,\"currency\":\"EGP\"},\"currentPrice\":{\"amount\":10000.00,"
                        + "\"currency\":\"EGP\"},\"fareStatus\":2,\"flightToken\":\"TOK\"}");

        when(imports.recheck(any(), any())).thenReturn(
                new ImportPnrService.Recheck(new BigDecimal("10000"), session("10500.5", true)));
        FareConfirmationResponse up = service.pricing(USER, "TOK", null);
        assertThat(up.fareStatus()).isZero();
        assertThat(up.flight().offers()).hasSize(1);
        when(imports.recheck(any(), any())).thenReturn(
                new ImportPnrService.Recheck(new BigDecimal("10000"), session("9000", true)));
        assertThat(service.pricing(USER, "TOK", 0).fareStatus()).isEqualTo(1);
    }

    @Test
    void onlyAutomaticTicketing() {
        assertThatThrownBy(() -> service.pricing(USER, "TOK", 1)).isInstanceOfSatisfying(LegacyApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.pricing(USER, "", 0)).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(400));
        verifyNoInteractions(imports);
    }

    @Test
    void payingUsesTheServersChargeAndAnswersTheOrder() {
        BookingAgent agent = new BookingAgent(7, "AGN1", "A", "BR1", "B", "11", "12", "67", null, 11, 12, "c", "ODY",
                "n");
        when(holdBooking.agent(USER)).thenReturn(agent);
        when(paymentModes.chargePercent(USER, 2, 0.0)).thenReturn(0.0);
        when(payments.pay(any())).thenReturn(new ImportPnrPayService.Placed("ORD", "REF", "TR", null));

        BookAndPayResponse response = service.pay(USER, " TOK ", request(2), "sess");

        assertThat(response.orderId()).isEqualTo("ORD");
        assertThat(response.paymentMethodResponse()).isNull();
        verify(paymentModes).requireAllowed(USER, 2, false);
        ArgumentCaptor<ImportPnrPayService.Request> request =
                ArgumentCaptor.forClass(ImportPnrPayService.Request.class);
        verify(payments).pay(request.capture());
        assertThat(request.getValue().token()).isEqualTo("TOK");
        assertThat(request.getValue().mode()).isEqualTo(PaymentMode.WALLET);
        assertThat(request.getValue().payer().organization()).isEqualTo("AGN1");
        assertThat(request.getValue().returnUrl()).isNull();
    }

    @Test
    void payingNeedsATokenAMethodAnAllowedReturnPageAndAutomaticTicketing() {
        assertThatThrownBy(() -> service.pay(USER, " ", request(2), "s"))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
        assertThatThrownBy(() -> service.pay(USER, "T", null, "s")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.pay(USER, "T", request(1), "s")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.pay(USER, "T", request(16), "s"))
                .hasMessage(BookingPaymentPortalService.MSG_RETURN_URL);
        assertThatThrownBy(() -> service.pay(USER, "T", new PayImportPnrRequest(new BookAndPayRequest.PaymentChoice(2,
                0.0), 1, false, null, null), "s")).hasMessage(ImportPnrPortalService.MSG_TICKETING_TYPE);
        verifyNoInteractions(payments);
    }

    private static PayImportPnrRequest request(int mode) {
        return new PayImportPnrRequest(new BookAndPayRequest.PaymentChoice(mode, 0.0), 0, false, "https://evil", null);
    }
}
