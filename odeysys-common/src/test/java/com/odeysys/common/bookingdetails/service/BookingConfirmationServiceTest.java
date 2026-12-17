package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.AirportName;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.AllowanceRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.BookRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.EquipmentRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.InvoiceAmounts;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.PaymentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.Fares;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookingConfirmationServiceTest {

    private static final Timestamp CREATED = Timestamp.valueOf("2026-12-01 09:05:00");
    private static final Timestamp TICKETING = Timestamp.valueOf("2026-12-02 15:04:05");

    private final BookingDetailsRepository bookings = mock(BookingDetailsRepository.class);
    private final BookingConfirmationRepository repository = mock(BookingConfirmationRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final BookingConfirmationService service =
            new BookingConfirmationService(bookings, repository, settings);

    @BeforeEach
    void setUp() {
        when(bookings.agentOrder("ORD1")).thenReturn(Optional.of(new AgentOrderRow(9, "ORD1", "AGN1", "BR1", 1, "EGP",
                CREATED, 2, 0, 0, null)));
        when(bookings.segments(any())).thenReturn(List.of(segment("SP1", "AP1")));
        when(bookings.legs(any())).thenReturn(List.of(
                leg(1, "CAI", "IST", "08:00:00", "10:00:00", "MS", null),
                leg(2, "IST", "DXB", "12:30:00", "17:00:00", "TK", "BUSINESS")));
        when(bookings.passengers(any())).thenReturn(List.of(passenger(1, 0), passenger(2, 1)));
        when(bookings.paxSegments(any())).thenReturn(List.of(
                new PaxSegmentRow(5, 1, 1, "T1", 2, 100.0, "{MS=77}", Fares.NONE)));
        when(bookings.ssrs(any())).thenReturn(List.of(
                new SsrRow(5, 1, 1, 1, 1, "BAG", 0, 25.5, "20KG", "EGP"),
                new SsrRow(5, 1, 1, 1, 2, "BUN", 3, 10, "Flex", "EGP")));
        when(bookings.organizationName("AGN1")).thenReturn(Optional.of("Agency One"));
        when(repository.newestPayment("ORD1")).thenReturn(Optional.of(new PaymentRow(1, 2, 0, 5.25, 12)));
        when(repository.invoice(5)).thenReturn(Optional.of(new InvoiceAmounts("EGP", 100, 20, 5, 2, 1, 3, 4, 6, 0,
                137.201)));
        when(repository.allowances(5)).thenReturn(List.of(new AllowanceRow(1, "7KG", "20KG", "5KG", null, null)));
        when(repository.equipment(5)).thenReturn(List.of(new EquipmentRow(1, 1, "738")));
        when(repository.airportNames(any())).thenReturn(Map.of("CAI", new AirportName("Cairo Intl", "Cairo"),
                "DXB", new AirportName("Dubai Intl", "Dubai")));
        when(repository.airlineNames(any())).thenReturn(Map.of("MS", "EgyptAir"));
        when(repository.contactName("AGN1")).thenReturn(Optional.of("Mona"));
        when(repository.logoPath("AGN1")).thenReturn(Optional.empty());
        when(repository.supplierError(anyString())).thenReturn(Optional.empty());
        when(repository.flightTerms(anyInt(), anyInt(), anyString())).thenReturn(Optional.of("It's final"));
        book(2, "NDCGal", more(0));
    }

    @Test
    void confirmationPage() {
        BookingConfirmationResponse page = load(false);

        assertThat(page.paymentStatus()).isTrue();
        assertThat(page.paymentSurcharge()).isEqualTo(5.25);
        assertThat(page.holdMsg()).isNull();
        assertThat(page.userInfo().name()).isEqualTo("Agency One");
        assertThat(page.userInfo().logoPath()).isNull();
        assertThat(page.logoPath()).isEmpty();
        assertThat(page.logoName()).isEqualTo("One*s Travel");
        assertThat(page.agentName()).isEqualTo("Mona");
        assertThat(page.termsAndConditions()).isEqualTo("It~s final");
        assertThat(page.bundleMap()).containsOnlyKeys("CAI-DXB");
        assertThat(page.baggageMap().get("Ali Hassan").getFirst().baggage()).isEqualTo("20KG EGP 25.5");
        assertThat(page.flightInfo().bookingDate()).isEqualTo("2026-12-01T09:05:00");
        assertThat(page.passengerInfo().noOfAdults()).isEqualTo(1);
        assertThat(page.passengerInfo().noOfChilds()).isEqualTo(1);
        assertThat(page.passengerSSrSummary().baggageValue()).hasToString("25.50");
    }

    @Test
    void invoiceRoundsAsLegacy() {
        BookingConfirmationResponse.InvoiceInfo invoice = load(false).invoiceInfo();

        // 100 * 1.5 + 5 + 6 + 3 + 4; taxes 20 * 1.5; the total goes up to a whole unit, then the bank charge
        assertThat(invoice.totalFare()).hasToString("168.00");
        assertThat(invoice.totalTax()).hasToString("30.00");
        assertThat(invoice.feeNTaxes()).hasToString("20.00");
        assertThat(invoice.agencyInvoiceAmt()).hasToString("137");
        assertThat(invoice.totalAmt()).hasToString("143.25");
        assertThat(ConfirmationAmounts.total(137.2011, 0, 1)).isEqualTo(137.202);
    }

    @Test
    void multiCityAirArabiaTakesTheBookingTaxes() {
        FlightBookRow book = new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI", "DXB", 3, 2, 2, 0, "EGP", null,
                CREATED, 7, "AirArbia", false, null);
        InvoiceAmounts amounts = new InvoiceAmounts("EGP", 100, 20, 0, 0, 0, 0, 0, 0, 1, 100);

        assertThat(ConfirmationAmounts.invoice(book, more(0), amounts, 0, 2, 2, 1).totalTax()).hasToString("60.00");
    }

    @Test
    void journeyWithCabinWaitingTimeAndNames() {
        BookingConfirmationResponse.JourneyInfo journey = load(false).journeyInfoList().getFirst();

        assertThat(journey.originCity()).isEqualTo("Cairo");
        assertThat(journey.adultCabinBagAllowance()).isEqualTo("7KG");
        assertThat(journey.departureDateValue()).isEqualTo("2026-12-20");
        assertThat(journey.segmentList().getFirst()).satisfies(s -> {
            assertThat(s.cabinClass()).isEqualTo("ECONOMY");
            assertThat(s.airlineName()).isEqualTo("EgyptAir");
            assertThat(s.flightSwitchingWaitingTime()).isEmpty();
            assertThat(s.departureDateTime()).isEqualTo("2026-12-20T08:00");
            assertThat(s.equipment()).isEqualTo("738");
            assertThat(s.destination().cityName()).isEmpty();
        });
        assertThat(journey.segmentList().get(1)).satisfies(s -> {
            assertThat(s.cabinClass()).isEqualTo("BUSINESS");
            assertThat(s.flightSwitchingWaitingTime()).isEqualTo("2 h 30 m");
        });
        assertThat(BookingConfirmationService.waitingTime("2026-12-20 10:00", "2026-12-20 12:00")).isEmpty();
    }

    @Test
    void eTicketWithoutPricesHidesThem() {
        book(2, "NDCGal", more(1));

        BookingConfirmationResponse eTicket = load(true);
        assertThat(eTicket.invoiceInfo()).isNull();
        assertThat(eTicket.passengerSSrSummary()).isNull();
        assertThat(eTicket.baggageMap().get("Ali Hassan").getFirst().baggage()).isEqualTo("20KG ");
        assertThat(load(false).invoiceInfo()).isNotNull();
    }

    @Test
    void cancelledBookingShowsNoInvoice() {
        book(8, "NDCGal", more(0));
        assertThat(load(false).invoiceInfo()).isNull();
    }

    @Test
    void holdMessages() {
        assertThat(hold("NDCGal", "SP1", "AP1")).isEqualTo(" Your Booking has been on hold for GDS PNR number: SP1 and "
                + "last ticketing date is 02-12-2026 3:04:05 PM");
        assertThat(hold("Galileo", "SP1", "AP1")).isEqualTo(" Your Booking has been on hold for GDS PNR number: SP1 and "
                + "TimeLimit is 21NOV 1351 CAI");
        assertThat(hold("AirBlue", "SP1", "AP1")).isEqualTo(" Your booking has been on hold for PNR number: AP1 and "
                + "last ticketing date is 02-12-2026 3:04:05 PM");
        assertThat(hold("Sabre", null, "AP1")).isNull();
    }

    @Test
    void paidStatusPerGateway() {
        assertThat(BookingConfirmationService.isPaid(new PaymentRow(2, 0, 0, 0, 4))).isTrue();
        assertThat(BookingConfirmationService.isPaid(new PaymentRow(1, 1, 10, 0, 5))).isTrue();
        assertThat(BookingConfirmationService.isPaid(new PaymentRow(1, 1, 10, 0, 4))).isFalse();
        assertThat(BookingConfirmationService.isPaid(new PaymentRow(1, 16, 10, 0, 12))).isFalse();
    }

    @Test
    void failedLookupsLeaveTheirPartEmpty() {
        when(repository.supplierError(anyString())).thenThrow(new IllegalStateException("db"));
        when(repository.flightTerms(anyInt(), anyInt(), anyString())).thenThrow(new IllegalStateException("db"));

        assertThat(load(false).termsAndConditions()).isEmpty();
    }

    @Test
    void otherAgencyAndUnknownOrder() {
        assertThatThrownBy(() -> service.load("ORD1", viewer("AGN2"), true))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(401));
        assertThatThrownBy(() -> service.load("NONE", viewer("AGN1"), true))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
    }

    @Test
    void jsonOrderIsLegacys() {
        JsonMapper mapper = JsonMapper.builder().disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
        JsonNode json = mapper.valueToTree(load(false));

        assertThat(json.propertyNames()).containsExactly("orderType", "paymentSurcharge", "paymentStatus", "holdMsg",
                "userInfo", "bundleMap", "baggageMap", "termsAndConditions", "agentName", "agentId", "logoName",
                "logoPath", "errorMsg", "agencyLegalType", "bookingInProgress", "ancillariesRemovedByReissue",
                "flightDateChanged", "importPnr", "flightInfo", "invoiceInfo", "journeyInfoList",
                "passengerSSrSummary", "passengerInfo");
    }

    private BookingConfirmationResponse load(boolean eTicket) {
        return service.load("ORD1", viewer("AGN1"), eTicket);
    }

    private static BookingConfirmationService.Viewer viewer(String agency) {
        return new BookingConfirmationService.Viewer(agency, "One's Travel", "40", "3", "65", "a@b.c", "010", 0, 0);
    }

    private void book(int status, String supplier, BookRow more) {
        when(bookings.flightBooks("ORD1")).thenReturn(List.of(new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI",
                "DXB", 1, 2, status, 0, "EGP", null, CREATED, 7, supplier, false, null)));
        when(repository.book(5)).thenReturn(Optional.of(more));
    }

    private static BookRow more(int emailNotification) {
        return new BookRow(emailNotification, 40, 1.5, TICKETING, null, false, false);
    }

    private static String hold(String supplier, String spPnr, String airlinePnr) {
        return BookingConfirmationService.holdMessage(new FlightBookRow(5, "BR-1", "ORD1", "AGN1", "BR1", "CAI", "DXB",
                1, 2, 3, 0, "EGP", "ADTK1GTOMS BY 21NOV 1351 CAI", CREATED, 7, supplier, false, null), more(0),
                List.of(segment(spPnr, airlinePnr)));
    }

    private static SegmentRow segment(String spPnr, String airlinePnr) {
        return new SegmentRow(5, 1, "CAI", "DXB", CREATED, "Y", 1, airlinePnr, spPnr, "23KG", 2);
    }

    private static LegRow leg(int order, String from, String to, String dept, String arr, String airline,
                              String cabin) {
        return new LegRow(5, 1, order, from, to, "2026-12-20", "2026-12-20", dept, arr, airline, "10" + order, "1", "2",
                "2h 0m", 0, "Y", airline, cabin);
    }

    private static PassengerRow passenger(int no, int type) {
        return new PassengerRow(5, "BR-1", no, 1, no == 1 ? "Ali" : "Sara", null, "Hassan", 30, 1, type,
                no == 1 ? 1 : 0, null, null, null, null, null, null, null, null, 0, 0, 0, null);
    }
}
