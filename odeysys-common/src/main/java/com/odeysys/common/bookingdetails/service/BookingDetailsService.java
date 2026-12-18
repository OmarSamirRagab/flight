package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.AgentOrder;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.ClientInfo;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.CostingPayment;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.DocsAndNotes;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.Document;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.IssuedVoucher;
import com.odeysys.common.bookingdetails.dto.ItineraryItem;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Actions;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Flight;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Journey;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.AutoReissueHistory;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Refund;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Segment;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Warning;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.WarningType;
import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.EmdRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CustomerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.NoteRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ProductRefRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundDetailsRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestPassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.TransactionRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * {@code GET /v2/bookingDetails2/itinerary/{orderId}} on the portal: legacy {@code BookingDetailsServiceImpl
 * .getBookingDetails(..)} with {@code isPortal} true.
 *
 * <p>Built so far: the order, its client, every flight booking with its journeys, flights and passengers, the hold
 * time-limit warning, the issued-voucher list, refunds, the passengers' refund status and cancellation charge, and the
 * auto-reissue history ({@link BookingRefunds}), costing ({@link BookingCosting}), notes ({@link BookingNotes}),
 * documents, the passengers' extras ({@link BookingPassengerExtras}) and the action buttons
 * ({@link BookingActionsService}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingDetailsService {

    static final String NOT_FOUND = "We couldn’t find any booking with order ID (%s).";
    static final String LOCK_DURATION_MINUTES = "CANCEL_VOID_LOCK_DURATION_MINUTES";
    static final int DEFAULT_LOCK_DURATION_MINUTES = 5;
    static final String SHOW_BOOKING_UNDER_PROCESS = "SHOW_BOOKING_UNDER_PROCESS";
    static final String CHECK_TERMINAL = "Please Check Terminal Information with Airline";
    static final String HOLD_TIME_LIMIT_TITLE = "Hold time limit: ";
    static final String HOLD_TIME_LIMIT_MESSAGE = "After this time the supplier releases the hold and a penalty may "
            + "apply. Complete the payment before the time limit.";
    /** Legacy payment status of a booking without a product reference or transaction. */
    static final int NO_PAYMENT_STATUS = 111;
    static final int BOOKED = 2;
    static final int ON_HOLD = 3;
    static final int ADULT = 0;
    static final int SSR_BUNDLE = 3;
    /** {@code ImportCaseEnum.MANUAL} ordinal. */
    static final int IMPORT_MANUAL = 0;
    /** Order types whose customer city is kept as typed (insurance, car, meet and greet, other module). */
    static final Set<Integer> CITY_AS_TYPED = Set.of(3, 2, 4, 33);
    /** {@code models.sharedtypes.TravelDocType} by ordinal. */
    static final List<String> TRAVEL_DOC_TYPES = List.of("None", "Passport", "IQAMA", "NationalId");
    static final String PORTAL = "Portal";
    static final String ADMIN = "Admin";

    private final BookingDetailsRepository repository;
    private final UserRepository users;
    private final SystemSettingService settings;
    private final BookingActionsService actionsService;

    /** The logged-in portal user asking for the page. */
    public record Viewer(Integer userId, String agencyCode) {}

    public BookingDetailsResponse load(String orderId, Viewer viewer) {
        List<FlightBookRow> books = repository.flightBooks(orderId);
        if (books.isEmpty()) {
            throw new LegacyErrorModelException(409, String.format(NOT_FOUND, orderId));
        }
        if (books.getFirst().agencyId() == null || !books.getFirst().agencyId().equals(viewer.agencyCode())) {
            log.warn("[BookingDetailsService][load] order={} refused: other agency", orderId);
            throw LegacyErrorModelException.unauthorized();
        }
        Children children = children(books);
        Map<Integer, Optional<User>> userCache = new HashMap<>();
        Function<Integer, Optional<User>> user = id -> userCache.computeIfAbsent(id, users::findById);

        Optional<AgentOrderRow> order = repository.agentOrder(orderId);
        List<NoteRow> notes = order.map(o -> BookingNotes.sorted(repository.notes(o.id()))).orElse(List.of());
        Optional<String> firstNote = notes.stream().findFirst()
                .map(n -> n.noteText() == null ? "" : n.noteText());
        List<TransactionRow> transactions = repository.orderTransactions(orderId);
        Map<String, Integer> paymentStatusByTransaction = new HashMap<>();
        transactions.forEach(t -> paymentStatusByTransaction.put(t.transactionId(), t.currentPaymentStatus()));

        ClientInfo client = null;
        AgentOrder agentOrder = null;
        DocsAndNotes docs = null;
        if (order.isPresent()) {
            AgentOrderRow o = order.get();
            client = clientInfo(o);
            agentOrder = agentOrder(o, books.getFirst(), viewer, user);
            docs = new DocsAndNotes(null, documents(o),
                    BookingNotes.notes(notes, airlinePnr(books.getFirst(), children), viewer.userId(), user),
                    issuedVouchers(books, children));
        }

        List<ItineraryItem> itineraries = new ArrayList<>();
        List<CostingPayment> costing = new ArrayList<>();
        List<PassengerInfo> passengerInfos = new ArrayList<>();
        for (FlightBookRow book : books) {
            Flight flight = flight(book, children, order.orElse(null), firstNote, transactions,
                    paymentStatusByTransaction, viewer, user);
            List<Passenger> passengers = passengers(book, children);
            RefundDetailsRow refundDetails = repository.refundDetails(book.bookingRefNo()).orElse(null);
            List<RefundRequestRow> requests = repository.refundRequests(book.bookingRefNo());
            Map<Integer, List<RefundRequestPassengerRow>> requestPassengers = repository
                    .refundRequestPassengers(requests.stream().map(RefundRequestRow::autoRefundId).toList()).stream()
                    .collect(Collectors.groupingBy(RefundRequestPassengerRow::autoRefundId));
            List<Refund> refunds = BookingRefunds.refunds(refundDetails, requests, requestPassengers,
                    BookingRefunds.passengerNames(passengers));
            if (refundDetails != null && refundDetails.refundId() != null) {
                passengers = BookingRefunds.withRecordedRefund(passengers,
                        repository.cancellationsByRefundId(refundDetails.refundId()));
            } else {
                int countryId = repository.branchCountryId(book.branchId());
                passengers = BookingRefunds.withCancellationRule(passengers,
                        repository.cancellationRule(countryId).orElse(null));
            }
            passengers = new ArrayList<>(BookingRefunds.withRequestStatus(passengers,
                    repository.refundRequestPassengerStatuses(book.bookingRefNo())));
            Actions actions = null;
            if (order.isPresent()) {
                BookingActionsService.Result result = actionsService.actions(new BookingRows(book,
                        children.segments(book.id()), children.legs(book.id()), children.paxSegments(book.id()),
                        children.invoices(book.id())), flight.agentBookingStatus(), passengers);
                actions = result.actions();
                passengers = result.passengers();
            }
            itineraries.add(new ItineraryItem(autoReissueHistory(book.bookingRefNo()), flight, refunds,
                    passengers, journeys(book, children), actions));
            List<SsrRow> ssrs = children.ssrs(book.id());
            if (order.isPresent()) {
                ssrs = BookingPassengerExtras.withoutRepeatedBundles(ssrs);
                costing.add(BookingCosting.costing(book, children.segments(book.id()), children.passengers(book.id()),
                        children.paxSegments(book.id()), children.invoices(book.id()), ssrs,
                        repository.charges(order.get().id(), book.bookingRefNo()),
                        repository.discounts(order.get().id(), book.bookingRefNo())));
            } else {
                costing.add(CostingPayment.empty());
            }
            passengerInfos.add(BookingPassengerExtras.passengerInfo(book, children.segments(book.id()),
                    children.legs(book.id()), children.passengers(book.id()), children.paxSegments(book.id()), ssrs,
                    children.emds(book.id())));
        }
        return new BookingDetailsResponse(client, itineraries, costing,
                settings.isActionEnabled(SHOW_BOOKING_UNDER_PROCESS), passengerInfos, agentOrder, docs);
    }

    /** Legacy {@code ReissueHistoryService.autoReissueHistoryFor}: a failed lookup is logged and shows no history. */
    private List<AutoReissueHistory> autoReissueHistory(String bookingRef) {
        if (bookingRef == null || bookingRef.isBlank()) {
            return List.of();
        }
        try {
            return BookingRefunds.autoReissueHistory(bookingRef, repository.autoReissueHistory(bookingRef));
        } catch (DataAccessException e) {
            log.error("[BookingDetailsService][autoReissueHistory] booking={} history not read", bookingRef, e);
            return List.of();
        }
    }

    // ---------------------------------------------------------------- order

    private AgentOrder agentOrder(AgentOrderRow o, FlightBookRow firstBook, Viewer viewer,
                                  Function<Integer, Optional<User>> user) {
        String lockHolderName = null;
        String lockerType = null;
        boolean portalUserHasNotReleasedLock = false;
        int lockDuration = lockDurationMinutes(settings);
        if (o.lastLockAcquiredBy() > 0) {
            Optional<User> locker = user.apply(o.lastLockAcquiredBy());
            if (locker.isPresent() && o.lockedStatus() == 1) {
                lockHolderName = locker.get().getFirstName();
                lockerType = userType(locker.get());
                boolean expired = o.lastLockAcquiredDate() != null
                        && System.currentTimeMillis() - o.lastLockAcquiredDate().getTime() > lockDuration * 60_000L;
                portalUserHasNotReleasedLock = PORTAL.equals(lockerType)
                        && (expired || Objects.equals(viewer.userId(), locker.get().getUserId()));
            }
        }
        String agencyName = o.agencyId() == null ? null : organizationName(o.agencyId());
        String branchName = o.branchId() == null ? null : organizationName(o.branchId());
        String createdByName = branchName != null && "null".equalsIgnoreCase(agencyName) ? branchName : agencyName;
        Integer editable = viewer.userId() == null ? null
                : viewer.userId().equals(o.lastLockAcquiredBy()) && o.lockedStatus() == 1 ? 1 : 0;
        return new AgentOrder(createdByName, lockHolderName, o.orderId(), o.orderType(), o.lockedStatus(),
                lockDuration, o.creationTime(), o.lastLockAcquiredBy(), lockerType, portalUserHasNotReleasedLock,
                o.agentBookStatus(), o.id(), o.orderCurrency(), o.branchId(), o.agencyId(), "",
                firstBook.flightDocUrl(), firstBook.createdBy(), editable);
    }

    /** By sequence; legacy gave them in no fixed order. */
    private List<Document> documents(AgentOrderRow o) {
        return repository.documents(o.id()).stream()
                .map(d -> new Document(d.docSeq(), d.documentPath(), d.fileName(), d.creationTime())).toList();
    }

    private static String airlinePnr(FlightBookRow book, Children children) {
        List<SegmentRow> segments = children.segments(book.id());
        return segments.isEmpty() || segments.getFirst().airlinePnr() == null ? "" : segments.getFirst().airlinePnr();
    }

    /** Legacy {@code getOrgNameFromOrgId}: the group name, or the id itself when there is none. */
    private String organizationName(String organizationId) {
        return repository.organizationName(organizationId).orElse(organizationId);
    }

    static int lockDurationMinutes(SystemSettingService settings) {
        try {
            return settings.getValue(LOCK_DURATION_MINUTES).map(v -> Integer.parseInt(v.trim()))
                    .orElse(DEFAULT_LOCK_DURATION_MINUTES);
        } catch (NumberFormatException e) {
            return DEFAULT_LOCK_DURATION_MINUTES;
        }
    }

    private ClientInfo clientInfo(AgentOrderRow o) {
        Optional<CustomerRow> row = repository.customer(o.id());
        if (row.isEmpty()) {
            return new ClientInfo(null, null, null, null, null, null, null, null, null, null, null, null);
        }
        CustomerRow c = row.get();
        String country = c.country();
        if (country != null && !country.isEmpty()) {
            country = repository.countryName(country).orElse(country);
        }
        String city = c.city();
        if (city != null && !city.isEmpty() && !CITY_AS_TYPED.contains(o.orderType())) {
            city = parseInt(city).flatMap(repository::cityName).orElse(city);
        }
        String address = c.address();
        if (c.travelerId() != null && !c.travelerId().isEmpty()) {
            Optional<String> profileAddress = parseInt(c.travelerId()).flatMap(repository::travellerAddress)
                    .filter(a -> !a.isEmpty());
            if (profileAddress.isPresent()) {
                address = profileAddress.get();
            }
        }
        return new ClientInfo(c.firstName(), c.lastName(), c.customerType(), c.travelerId(), c.companyName(),
                c.emailId(), c.mobileNo(), address, city, country, c.identityNo(), travelDocType(c.identityType()));
    }

    // ---------------------------------------------------------------- flight booking

    @SuppressWarnings("java:S107")
    private Flight flight(FlightBookRow book, Children children, AgentOrderRow order, Optional<String> firstNote,
                          List<TransactionRow> transactions, Map<String, Integer> paymentStatusByTransaction,
                          Viewer viewer, Function<Integer, Optional<User>> user) {
        List<SegmentRow> segments = children.segments(book.id());
        String gdsPnr = "";
        String airlinePnr = "";
        Timestamp travelDate = null;
        if (!segments.isEmpty()) {
            gdsPnr = segments.getFirst().spPnr();
            airlinePnr = segments.getFirst().airlinePnr();
            if (gdsPnr == null || gdsPnr.isEmpty()) {
                gdsPnr = airlinePnr;
            }
            travelDate = segments.getFirst().travelDate();
        }
        List<InvoiceRow> invoices = children.invoices(book.id());
        String invoiceNumber = invoices.isEmpty() ? "" : invoices.getFirst().invoiceNumber();
        int ticketPccId = invoices.isEmpty() ? 0 : invoices.getFirst().ticketingPccId();

        // legacy initFlightBook
        Optional<ProductRefRow> ref = repository.productRef(book.bookingRefNo());
        Optional<Integer> bookingPaymentStatus = repository.paymentStatusOfBooking(book.bookingRefNo());
        int paymentStatus = NO_PAYMENT_STATUS;
        if (ref.isPresent() && bookingPaymentStatus.isPresent()) {
            paymentStatus = Optional.ofNullable(paymentStatusByTransaction.get(ref.get().transactionId()))
                    .orElse(bookingPaymentStatus.get());
        }
        int lockedStatus = ref.map(ProductRefRow::lockedStatus).orElse(0);
        int lockedBy = ref.map(ProductRefRow::lockedReleasedBy).orElse(0);
        Timestamp refLockDate = ref.map(ProductRefRow::lockAcquiredReleasedDate).orElse(null);
        String lockHolderName = "";
        if (lockedBy != 0 && lockedStatus == 1) {
            lockHolderName = user.apply(lockedBy).map(User::getFirstName).orElse("");
        }

        // legacy setHolderName; without an order legacy used an empty one (not locked, no notes)
        int orderLockedStatus = order == null ? 0 : order.lockedStatus();
        boolean payAfterHold = firstNote.map(text -> !text.isEmpty()).orElse(false) && book.bookingStatus() == BOOKED;
        int lockerId;
        Timestamp lockDate;
        if (lockedStatus == 1 && orderLockedStatus == 0) {
            lockerId = lockedBy;
            lockDate = refLockDate;
        } else {
            lockerId = order == null ? 0 : order.lastLockAcquiredBy();
            lockDate = order == null ? null : order.lastLockAcquiredDate();
        }
        String lockerType = lockerId > 0 ? user.apply(lockerId).map(BookingDetailsService::userType).orElse(null)
                : null;
        String transactionId = null;
        if (book.supplierName() != null && !book.supplierName().isEmpty() && !transactions.isEmpty()) {
            String first = transactions.getFirst().transactionId();
            transactionId = first == null || first.isEmpty() ? null : first;
        }
        Integer editable = viewer.userId() == null ? null
                : viewer.userId().equals(lockedBy) && lockedStatus == 1 ? 1 : 0;
        Integer importCase = children.importCases().get(book.id());
        boolean importBooked = children.importCases().containsKey(book.id())
                && !Objects.equals(importCase, IMPORT_MANUAL);

        return new Flight(book.id(), null, book.bookingRefNo(), book.tripType(), travelDate,
                book.currency(), book.noOfPassenger(), null, book.bookingStatus(), book.origin(), book.destination(),
                flightSector(segments), airlinePnr, gdsPnr, paymentStatus, lockedBy, lockerType, lockedStatus, lockDate,
                ref.map(ProductRefRow::agentBookingStatus).orElse(0), invoiceNumber, book.supplierName(), ticketPccId,
                lockHolderName, book.bookingType(), importBooked, transactionId, editable, null, warnings(book),
                book.creationTime(), payAfterHold, SupplierAfterSales.ticketVoid(book.supplierName()),
                SupplierAfterSales.cancelBookAndHold(book.supplierName()),
                SupplierAfterSales.partialRefund(book.supplierName()));
    }

    private static List<Warning> warnings(FlightBookRow book) {
        String limit = book.holdTimeLimit();
        if (limit == null || limit.isBlank() || book.bookingStatus() != ON_HOLD) {
            return new ArrayList<>();
        }
        return new ArrayList<>(List.of(new Warning(HOLD_TIME_LIMIT_TITLE + limit, HOLD_TIME_LIMIT_MESSAGE,
                WarningType.WARNING, 0, false)));
    }

    /** Legacy {@code getFlightSector}: "A - B , C - D " (the last separator cut to its leading space). */
    static String flightSector(List<SegmentRow> segments) {
        StringBuilder sector = new StringBuilder();
        for (SegmentRow segment : segments) {
            if (segment.origin() == null || segment.destination() == null) {
                continue;
            }
            sector.append(segment.origin()).append(" - ").append(segment.destination()).append(" , ");
        }
        if (sector.length() >= 2) {
            sector.setLength(sector.length() - 2);
        }
        return sector.toString();
    }

    // ---------------------------------------------------------------- journeys

    private static List<Journey> journeys(FlightBookRow book, Children children) {
        Map<Integer, List<String>> bundles = bundleServices(children.ssrs(book.id()));
        List<LegRow> legs = children.legs(book.id());
        List<Journey> journeys = new ArrayList<>();
        for (SegmentRow segment : children.segments(book.id())) {
            List<Segment> flights = legs.stream().filter(leg -> leg.segmentRefNo() == segment.segmentNo())
                    .map(BookingDetailsService::segment).toList();
            journeys.add(new Journey(segment.origin(), segment.destination(), null, segment.bookingClass(),
                    segment.cabinClass(), segment.inclCheckInBaggage(), segment.travelDate(),
                    bundles.getOrDefault(segment.segmentNo(), List.of()), book.pnrReleased(),
                    new ArrayList<>(flights)));
        }
        return journeys;
    }

    private static Segment segment(LegRow leg) {
        StringBuilder sector = new StringBuilder().append(leg.origin()).append(" - ").append(leg.destination())
                .append(" ( ");
        if (leg.airlineCode() != null) {
            sector.append(leg.airlineCode()).append(" - ");
        }
        if (leg.flightNo() != null) {
            sector.append(leg.flightNo());
        }
        sector.append(" )");
        return Segment.of(leg.segmentRefNo(), leg.legOrder(), leg.operatingCarrier(), leg.origin(), leg.destination(),
                sector.toString(), leg.noOfStops(), leg.arrDate(), terminal(leg.deptTerminal()), leg.flightDuration(),
                leg.deptDate(), leg.deptTime(), terminal(leg.arrTerminal()), leg.bookingClass(), leg.cabinClass(),
                leg.arrTime());
    }

    private static String terminal(String terminal) {
        return terminal == null || terminal.isEmpty() ? CHECK_TERMINAL : terminal;
    }

    /**
     * Legacy {@code getBundleServices}: the bundle description split on commas, "[" turned into a space in the first
     * item and "]" dropped from the last; a later bundle of the same journey replaces an earlier one.
     */
    static Map<Integer, List<String>> bundleServices(List<SsrRow> rows) {
        Map<Integer, List<String>> bundles = new HashMap<>();
        for (SsrRow row : rows) {
            if (row.ssrType() != SSR_BUNDLE || row.description() == null || row.description().isEmpty()) {
                continue;
            }
            List<String> items = new ArrayList<>(Arrays.asList(row.description().split(",")));
            if (!items.isEmpty()) {
                items.set(0, items.getFirst().replace("[", " "));
                items.set(items.size() - 1, items.getLast().replace("]", ""));
            }
            bundles.put(row.segmentRefNo(), items);
        }
        return bundles;
    }

    // ---------------------------------------------------------------- passengers

    private List<Passenger> passengers(FlightBookRow book, Children children) {
        List<PassengerRow> rows = children.passengers(book.id());
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<String> codes = rows.stream().map(PassengerRow::nationality).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, String> countryNames = repository.countryNamesByCode(codes);
        Map<String, Integer> adultsByName = new HashMap<>();
        rows.stream().filter(p -> p.passengerType() == ADULT)
                .forEach(p -> adultsByName.put(p.firstName() + " " + p.lastName(), p.passengerNo()));
        List<PaxSegmentRow> paxSegments = children.paxSegments(book.id());

        List<Passenger> passengers = new ArrayList<>();
        for (PassengerRow p : rows) {
            List<PaxSegmentRow> own = paxSegments.stream().filter(s -> s.passengerNo() == p.passengerNo()).toList();
            int bookingStatus = own.isEmpty() ? -1 : own.getFirst().ticketBookingStatus();
            Double price = own.isEmpty() ? null : own.getFirst().paxFare();
            String ticketNo = own.stream().map(PaxSegmentRow::ticketNo).filter(Objects::nonNull).findFirst()
                    .orElse("");
            String nationality = countryNames.get(p.nationality() == null ? "" : p.nationality());
            passengers.add(new Passenger(p.title() == null ? 0 : p.title(), p.firstName(), p.lastName(), p.age(),
                    p.travellerId(), p.corporateId(), adultsByName.get(assignationName(p.associatedTo())),
                    p.emailId(), nationality == null ? p.nationality() : nationality, p.mobileNo(), ticketNo,
                    p.passportExpiryDate(), p.passportNo(), p.bookingRefNo(), p.middleName(), p.dob(), p.gender(),
                    p.phoneCode(), p.lastUpdatedBy(), p.passengerType(), bookingStatus, p.passengerNo(),
                    travelDocType(p.identityType()), null, null, price, false, false, false,
                    p.leadPassenger() == 1));
        }
        return passengers;
    }

    /** Legacy {@code getAssignationName}: the text before the first "-". */
    static String assignationName(String associatedTo) {
        if (associatedTo == null || associatedTo.isEmpty()) {
            return null;
        }
        String[] parts = associatedTo.split("-");
        return parts.length == 0 ? null : parts[0];
    }

    // ---------------------------------------------------------------- issued vouchers

    /** Legacy {@code mapToBookingDetailsIssuedVoucherDto}: dates written as {@link Timestamp#toString()}. */
    private static List<IssuedVoucher> issuedVouchers(List<FlightBookRow> books, Children children) {
        List<IssuedVoucher> vouchers = new ArrayList<>();
        for (FlightBookRow book : books) {
            List<SegmentRow> segments = children.segments(book.id());
            List<InvoiceRow> invoices = children.invoices(book.id());
            Timestamp travelDate = segments.isEmpty() ? null : segments.getFirst().travelDate();
            vouchers.add(new IssuedVoucher(voucherDescription(book.tripType(), segments),
                    travelDate == null ? null : travelDate.toString(), book.bookingRefNo(),
                    book.creationTime() == null ? null : book.creationTime().toString(), book.bookingStatus(),
                    invoices.isEmpty() ? null : invoices.getFirst().invoiceNumber()));
        }
        return vouchers;
    }

    /** One way: the last journey; round trip: the first two; multi-city: all, joined with ", ". */
    static String voucherDescription(int tripType, List<SegmentRow> segments) {
        List<String> parts = segments.stream().map(s -> s.origin() + " - " + s.destination()).toList();
        return switch (tripType) {
            case 1 -> parts.isEmpty() ? "" : parts.getLast();
            case 2 -> String.join(", ", parts.subList(0, Math.min(2, parts.size())));
            case 3 -> String.join(", ", parts);
            default -> "";
        };
    }

    // ---------------------------------------------------------------- helpers

    private static String userType(User user) {
        return user.getUserType() == User.TYPE_AGENT ? PORTAL : ADMIN;
    }

    private static String travelDocType(Integer ordinal) {
        return ordinal == null || ordinal < 0 || ordinal >= TRAVEL_DOC_TYPES.size() ? ""
                : TRAVEL_DOC_TYPES.get(ordinal);
    }

    private static Optional<Integer> parseInt(String value) {
        try {
            return Optional.of(Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private Children children(List<FlightBookRow> books) {
        List<Integer> ids = books.stream().map(FlightBookRow::id).toList();
        return new Children(group(repository.segments(ids), SegmentRow::bookId),
                group(repository.legs(ids), LegRow::bookId),
                group(repository.passengers(ids), PassengerRow::bookId),
                group(repository.paxSegments(ids), PaxSegmentRow::bookId),
                group(repository.invoices(ids), InvoiceRow::bookId),
                group(repository.ssrs(ids), SsrRow::bookId),
                group(repository.emds(ids), EmdRow::bookId),
                repository.importCases(ids));
    }

    private static <T> Map<Integer, List<T>> group(List<T> rows, Function<T, Integer> bookId) {
        return rows.stream().collect(Collectors.groupingBy(bookId, HashMap::new, Collectors.toList()));
    }

    /** Child rows of the order's flight bookings, per flight booking id. */
    private record Children(Map<Integer, List<SegmentRow>> segmentsByBook, Map<Integer, List<LegRow>> legsByBook,
            Map<Integer, List<PassengerRow>> passengersByBook, Map<Integer, List<PaxSegmentRow>> paxSegmentsByBook,
            Map<Integer, List<InvoiceRow>> invoicesByBook, Map<Integer, List<SsrRow>> ssrsByBook,
            Map<Integer, List<EmdRow>> emdsByBook, Map<Integer, Integer> importCases) {

        List<SegmentRow> segments(int id) {
            return segmentsByBook.getOrDefault(id, List.of());
        }

        List<LegRow> legs(int id) {
            return legsByBook.getOrDefault(id, List.of());
        }

        List<PassengerRow> passengers(int id) {
            return passengersByBook.getOrDefault(id, List.of());
        }

        List<PaxSegmentRow> paxSegments(int id) {
            return paxSegmentsByBook.getOrDefault(id, List.of());
        }

        List<InvoiceRow> invoices(int id) {
            return invoicesByBook.getOrDefault(id, List.of());
        }

        List<SsrRow> ssrs(int id) {
            return ssrsByBook.getOrDefault(id, List.of());
        }

        List<EmdRow> emds(int id) {
            return emdsByBook.getOrDefault(id, List.of());
        }
    }
}
