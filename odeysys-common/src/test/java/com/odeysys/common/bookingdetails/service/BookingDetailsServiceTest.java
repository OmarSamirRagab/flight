package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse;
import com.odeysys.common.bookingdetails.dto.ItineraryItem;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.NoteRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CustomerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ProductRefRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.TransactionRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.LocalDateTime;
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

class BookingDetailsServiceTest {

    private static final String ORDER = "AGN1ORD261216ABCDEF";
    private static final String REF = "ODY-BR-F261216XYZ123";
    private static final Timestamp CREATED = Timestamp.valueOf(LocalDateTime.of(2026, 12, 16, 19, 4, 12));
    private static final Timestamp TRAVEL = Timestamp.valueOf(LocalDateTime.of(2026, 12, 20, 0, 0));

    private final BookingDetailsRepository repository = mock(BookingDetailsRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final BookingActionsService actionsService = mock(BookingActionsService.class);
    private final BookingDetailsService service = new BookingDetailsService(repository, users, settings,
            actionsService);

    @BeforeEach
    void defaults() {
        when(repository.segments(any())).thenReturn(List.of(
                new SegmentRow(7, 1, "DXB", "CAI", TRAVEL, "Y", 1, "ABC123", null, "20KG", 3),
                new SegmentRow(7, 2, "CAI", "DXB", TRAVEL, "Y", 1, "ABC123", null, "20KG", 3)));
        when(repository.legs(any())).thenReturn(List.of(
                new LegRow(7, 1, 1, "DXB", "CAI", "2026-12-20", "2026-12-20", "9:30", "11:00", "MS", "911", null,
                        "2", "3h", 0, "Y", "MS", "Economy"),
                new LegRow(7, 2, 1, "CAI", "DXB", "2026-12-27", "2026-12-27", "15:00", "19:00", "MS", "912", "1",
                        "", "3h", 0, "Y", "MS", "Economy")));
        when(repository.passengers(any())).thenReturn(List.of(
                passenger(1, 0, "Ahmed", "Hassan", "EG", null, 1, 1),
                passenger(2, 2, "Baby", "Hassan", "XX", "Ahmed Hassan-1", 0, 1)));
        when(repository.paxSegments(any())).thenReturn(List.of(
                new PaxSegmentRow(7, 1, 1, null, 3, 500.5),
                new PaxSegmentRow(7, 1, 2, "0771234567890", 2, 600.0)));
        when(repository.invoices(any())).thenReturn(List.of(new InvoiceRow(7, "INV-1", 12)));
        when(repository.ssrs(any())).thenReturn(List.of(bundle(7, "[Meal,Seat,20KG]")));
        when(repository.importCases(any())).thenReturn(Map.of());
        when(repository.countryNamesByCode(any())).thenReturn(Map.of("EG", "Egypt"));
        when(repository.orderTransactions(ORDER)).thenReturn(List.of(new TransactionRow("TX-2", 1)));
        when(repository.organizationName(anyString())).thenReturn(Optional.empty());
        when(repository.organizationName("AGN1")).thenReturn(Optional.of("Best Travel"));
        when(repository.productRef(REF)).thenReturn(Optional.empty());
        when(repository.paymentStatusOfBooking(REF)).thenReturn(Optional.empty());
        when(repository.notes(anyInt())).thenReturn(List.of());
        when(repository.customer(anyInt())).thenReturn(Optional.empty());
        when(users.findById(any())).thenReturn(Optional.empty());
        when(settings.getValue(any())).thenReturn(Optional.empty());
        when(actionsService.actions(any(), anyInt(), any()))
                .thenAnswer(call -> new BookingActionsService.Result(null, call.getArgument(2)));
    }

    @Test
    void unknownOrderIsLegacyConflict() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of());

        assertThatThrownBy(() -> service.load(ORDER, viewer()))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(409);
                    assertThat(e.getTypeCode()).isNull();
                    assertThat(e.getMessage()).isEqualTo("We couldn’t find any booking with order ID (" + ORDER + ").");
                });
    }

    @Test
    void otherAgencysOrderIsUnauthorized() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN9", 3)));

        assertThatThrownBy(() -> service.load(ORDER, viewer()))
                .isInstanceOfSatisfying(LegacyErrorModelException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(401);
                    assertThat(e.getMessage()).isEqualTo(LegacyErrorModelException.NOT_AUTHORIZED);
                });
    }

    @Test
    void heldBookingIsMappedLikeLegacy() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN1", 3)));
        when(repository.agentOrder(ORDER)).thenReturn(Optional.of(order(0, 0)));

        BookingDetailsResponse response = service.load(ORDER, viewer());

        ItineraryItem item = response.itineraryDataList().getFirst();
        ItineraryItem.Flight flight = item.flightBookingDetails();
        assertThat(flight.flightId()).isEqualTo(7);
        assertThat(flight.orderId()).isNull();
        assertThat(flight.gdsPNR()).isEqualTo("ABC123");
        assertThat(flight.airlinePNR()).isEqualTo("ABC123");
        assertThat(flight.sector()).isEqualTo("DXB - CAI , CAI - DXB ");
        assertThat(flight.invoiceNumber()).isEqualTo("INV-1");
        assertThat(flight.ticketPccId()).isEqualTo(12);
        assertThat(flight.paymentStatus()).isEqualTo(111);
        assertThat(flight.lockHolderName()).isEmpty();
        assertThat(flight.bookingType()).isNull();
        assertThat(flight.bookingTypeValue()).isEqualTo(1);
        assertThat(flight.transactionId()).isEqualTo("TX-2");
        assertThat(flight.isContentEditable()).isZero();
        assertThat(flight.ticketVoidAllowed()).isTrue(); // AJet
        assertThat(flight.cancelBookAndHoldAllowed()).isTrue();
        assertThat(flight.partialRefundAllowed()).isTrue();
        assertThat(flight.warnings()).singleElement()
                .satisfies(w -> assertThat(w.title()).isEqualTo("Hold time limit: 20DEC 1200"));

        assertThat(item.flightJourneyList()).hasSize(2);
        ItineraryItem.Journey out = item.flightJourneyList().getFirst();
        assertThat(out.sector()).isEqualTo("DXB To CAI");
        assertThat(out.bundleServices()).containsExactly(" Meal", "Seat", "20KG");
        assertThat(out.flightSegmentList()).singleElement().satisfies(leg -> {
            assertThat(leg.sector()).isEqualTo("DXB - CAI ( MS - 911 )");
            assertThat(leg.departureTerminal()).isEqualTo(BookingDetailsService.CHECK_TERMINAL);
            assertThat(leg.arrivalTerminal()).isEqualTo("2");
            assertThat(leg.departureDate()).isNotNull();
        });
        assertThat(item.flightJourneyList().get(1).flightSegmentList().getFirst().arrivalTerminal())
                .isEqualTo(BookingDetailsService.CHECK_TERMINAL);

        assertThat(item.passengerList()).hasSize(2);
        ItineraryItem.Passenger adult = item.passengerList().getFirst();
        assertThat(adult.nationality()).isEqualTo("Egypt");
        assertThat(adult.bookingStatus()).isEqualTo(3);
        assertThat(adult.passengerPrice()).isEqualTo(500.5);
        assertThat(adult.ticketNo()).isEmpty();
        assertThat(adult.identityType()).isEqualTo("Passport");
        assertThat(adult.leadPassenger()).isTrue();
        assertThat(adult.assignedTo()).isNull();
        ItineraryItem.Passenger infant = item.passengerList().get(1);
        assertThat(infant.nationality()).isEqualTo("XX");
        assertThat(infant.assignedTo()).isEqualTo(1);
        assertThat(infant.ticketNo()).isEqualTo("0771234567890");
        assertThat(infant.identityType()).isEqualTo("None");

        BookingDetailsResponse.AgentOrder agentOrder = response.agentOrder();
        assertThat(agentOrder.createdByName()).isEqualTo("Best Travel");
        assertThat(agentOrder.lockDurationMinutes()).isEqualTo(5);
        assertThat(agentOrder.docURL()).isEqualTo("/docs/7.pdf");
        assertThat(agentOrder.createdBy()).isEqualTo(55);
        assertThat(agentOrder.isContentEditable()).isZero();

        assertThat(response.docsAndNotes().dispatchList()).isNull();
        assertThat(response.docsAndNotes().issuedVoucherList()).singleElement().satisfies(v -> {
            assertThat(v.description()).isEqualTo("DXB - CAI, CAI - DXB");
            assertThat(v.travelDate()).isEqualTo("2026-12-20 00:00:00.0");
            assertThat(v.issuedOn()).isEqualTo("2026-12-16 19:04:12.0");
            assertThat(v.invoiceNo()).isEqualTo("INV-1");
        });
        assertThat(response.costingPaymentList()).singleElement()
                .satisfies(c -> assertThat(c.costingInfo().totalBookingAmt()).isEqualTo(1100.5));
        assertThat(response.passengerInfos()).singleElement()
                .satisfies(p -> assertThat(p.passengerInfoList()).hasSize(2));
        assertThat(response.clientInfo().identityType()).isNull();
    }

    @Test
    void lockAndPaymentComeFromTheProductReference() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN1", 2)));
        when(repository.agentOrder(ORDER)).thenReturn(Optional.of(order(0, 0)));
        when(repository.productRef(REF)).thenReturn(Optional.of(new ProductRefRow("TX-2", 1, 42, CREATED, 6)));
        when(repository.paymentStatusOfBooking(REF)).thenReturn(Optional.of(9));
        // the last modified note decides, and one never modified comes first
        when(repository.notes(anyInt())).thenReturn(List.of(note(1, "", TRAVEL), note(2, "Paid after hold", null)));
        User mona = user(42, "Mona", User.TYPE_AGENT);
        when(users.findById(42)).thenReturn(Optional.of(mona));

        ItineraryItem.Flight flight = service.load(ORDER, viewer()).itineraryDataList().getFirst()
                .flightBookingDetails();

        assertThat(flight.paymentStatus()).isEqualTo(1); // the order's transaction wins over the booking's
        assertThat(flight.lockedBy()).isEqualTo(42);
        assertThat(flight.lockedStatus()).isEqualTo(1);
        assertThat(flight.lockHolderName()).isEqualTo("Mona");
        assertThat(flight.lastLockAcquirerUserType()).isEqualTo("Portal");
        assertThat(flight.lockAcquiredReleasedDate()).isEqualTo(CREATED);
        assertThat(flight.agentBookingStatus()).isEqualTo(6);
        assertThat(flight.isContentEditable()).isEqualTo(1);
        assertThat(flight.payAfterHoldBooking()).isTrue();
        assertThat(flight.warnings()).isEmpty();
    }

    @Test
    void orderLockedByAnotherPortalUserIsReportedAfterTheLockExpires() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN1", 2)));
        when(repository.agentOrder(ORDER)).thenReturn(Optional.of(order(1, 77)));
        User sara = user(77, "Sara", User.TYPE_AGENT);
        when(users.findById(77)).thenReturn(Optional.of(sara));

        BookingDetailsResponse.AgentOrder agentOrder = service.load(ORDER, viewer()).agentOrder();

        assertThat(agentOrder.lockHolderName()).isEqualTo("Sara");
        assertThat(agentOrder.lastLockAcquirerUserType()).isEqualTo("Portal");
        assertThat(agentOrder.portalUserHasNotReleasedOrderLock()).isTrue(); // locked a day ago, 5 minutes allowed
        assertThat(agentOrder.isContentEditable()).isZero();
    }

    @Test
    void clientInfoNamesCountryAndCityAndTakesTheProfileAddress() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN1", 2)));
        when(repository.agentOrder(ORDER)).thenReturn(Optional.of(order(0, 0)));
        when(repository.customer(anyInt())).thenReturn(Optional.of(new CustomerRow("Ahmed", "Hassan", 1, "900",
                null, "a@b.c", "100", "typed address", "15", "60", "A1", 1)));
        when(repository.countryName("60")).thenReturn(Optional.of("Egypt"));
        when(repository.cityName(15)).thenReturn(Optional.of("Cairo"));
        when(repository.travellerAddress(900)).thenReturn(Optional.of("profile address"));

        BookingDetailsResponse.ClientInfo client = service.load(ORDER, viewer()).clientInfo();

        assertThat(client.nationality()).isEqualTo("Egypt");
        assertThat(client.city()).isEqualTo("Cairo");
        assertThat(client.address()).isEqualTo("profile address");
        assertThat(client.identityType()).isEqualTo("Passport");
    }

    @Test
    void withoutAnOrderOnlyTheBookingsAreSent() {
        when(repository.flightBooks(ORDER)).thenReturn(List.of(book("AGN1", 2)));
        when(repository.agentOrder(ORDER)).thenReturn(Optional.empty());

        BookingDetailsResponse response = service.load(ORDER, viewer());

        assertThat(response.clientInfo()).isNull();
        assertThat(response.agentOrder()).isNull();
        assertThat(response.docsAndNotes()).isNull();
        assertThat(response.costingPaymentList()).containsExactly(BookingDetailsResponse.CostingPayment.empty());
        assertThat(response.passengerInfos()).hasSize(1);
        assertThat(response.itineraryDataList()).hasSize(1);
        assertThat(response.itineraryDataList().getFirst().flightBookingDetails().transactionId()).isEqualTo("TX-2");
    }

    @Test
    void helpersFollowLegacy() {
        SegmentRow a = new SegmentRow(1, 1, "A", "B", TRAVEL, null, 0, null, null, null, 2);
        SegmentRow b = new SegmentRow(1, 2, "B", "C", TRAVEL, null, 0, null, null, null, 2);
        SegmentRow c = new SegmentRow(1, 3, "C", "D", TRAVEL, null, 0, null, null, null, 2);
        assertThat(BookingDetailsService.voucherDescription(1, List.of(a, b))).isEqualTo("B - C");
        assertThat(BookingDetailsService.voucherDescription(2, List.of(a, b, c))).isEqualTo("A - B, B - C");
        assertThat(BookingDetailsService.voucherDescription(3, List.of(a, b, c))).isEqualTo("A - B, B - C, C - D");
        assertThat(BookingDetailsService.flightSector(List.of())).isEmpty();
        assertThat(BookingDetailsService.assignationName("Ahmed Hassan-1")).isEqualTo("Ahmed Hassan");
        assertThat(BookingDetailsService.assignationName("")).isNull();
        assertThat(BookingDetailsService.bundleServices(List.of(bundle(1, "[Meal]"),
                bundle(1, "[Seat,Bag]")))).containsEntry(1, List.of(" Seat", "Bag"));
    }

    private static SsrRow bundle(int bookId, String description) {
        return new SsrRow(bookId, 1, 1, 1, 1, null, 3, 0, description, "AED");
    }

    private static NoteRow note(int seq, String text, Timestamp modified) {
        return new NoteRow(seq, 1, text, CREATED, 42, modified, 0, REF, 2);
    }

    private static BookingDetailsService.Viewer viewer() {
        return new BookingDetailsService.Viewer(42, "AGN1");
    }

    private static FlightBookRow book(String agencyId, int status) {
        return new FlightBookRow(7, REF, ORDER, agencyId, "BR1", "DXB", "DXB", 2, 2, status, 1, "AED",
                "20DEC 1200", CREATED, 55, "AJet", false, "/docs/7.pdf");
    }

    private static AgentOrderRow order(int lockedStatus, int lockedBy) {
        return new AgentOrderRow(100, ORDER, "AGN1", "BR1", 0, "AED", CREATED, 1, lockedStatus, lockedBy,
                Timestamp.valueOf(LocalDateTime.now().minusDays(1)));
    }

    private static PassengerRow passenger(int no, int type, String first, String last, String nationality,
                                          String associatedTo, int lead, int identityType) {
        return new PassengerRow(7, REF, no, 1, first, null, last, 30, 1, type, lead, "100", "1990-01-01",
                "a@b.c", "P1", "2030-01-01", type == 0 ? identityType : 0, nationality, associatedTo, 0, 0, 55,
                "+20");
    }

    private static User user(int id, String firstName, int type) {
        User user = mock(User.class);
        when(user.getUserId()).thenReturn(id);
        when(user.getFirstName()).thenReturn(firstName);
        when(user.getUserType()).thenReturn(type);
        return user;
    }
}
