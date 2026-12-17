package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.ActionResponse;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.ReleasePnrRepository;
import com.odeysys.common.bookingdetails.repository.ReleasePnrRepository.ReleasedPnr;
import com.odeysys.common.connector.SupplierConnector;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * What the itinerary asks of the supplier's own record of a PNR: its time limits, and its release after a void. Port of
 * legacy {@code BookingDetailsServiceImpl.getPortalTimeLimit} and {@code releasePnr}. The supplier is reached through a
 * {@link SupplierRecordConnector} bean (Galileo, Sabre, Amadeus and AirBlue/AirBlueKSA have one); a supplier without
 * one gets a clean refusal.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierRecordService {

    static final String INVALID_ORDER_ID = "INVALID ORDER ID";
    static final String SABRE = "Sabre";
    static final String TIME_LIMIT_NOT_CONNECTED = "The time limit of %s bookings is not available yet.";

    /** Both servers take the same key: legacy {@code @ConcurrencyLock(name = "release-pnr", key = "#flightId")}. */
    static final String LOCK_PREFIX = "concurrency:lock:release-pnr:";
    static final Duration LOCK_TTL = Duration.ofSeconds(300);
    private static final RedisScript<Long> UNLOCK = RedisScript.of(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    static final String NOT_FOUND = "Flight booking %s was not found.";
    static final String NOT_ALLOWED = "The PNR can be released only once, after the booking and all its tickets are "
            + "cancelled, voided or refunded.";
    static final String IN_PROGRESS = "A release of this PNR is already in progress. Please try again later.";
    static final String NOT_CONNECTED = "Releasing a PNR is not available yet for %s bookings.";
    static final String RELEASED = "PNR Released Successfully..!!";
    static final String FAILED = "The supplier did not release the PNR.";
    static final String NOT_RECORDED = "PNR released at the supplier, but the release could not be recorded. Do not "
            + "release it again; contact support.";
    static final String UNKNOWN = "The supplier did not confirm whether the PNR was released. Check the PNR with the "
            + "supplier before trying again.";
    private static final String PORTAL = "Portal";
    private static final DateTimeFormatter GMT = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm:ss 'GMT'", Locale.US);

    private final BookingDetailsRepository bookings;
    private final ReleasePnrRepository repository;
    private final OrderWorkflowRepository orders;
    private final BookingActionsService actions;
    private final SupplierAccountRepository accounts;
    private final List<SupplierRecordConnector> connectors;
    private final UserRepository users;
    private final StringRedisTemplate redis;

    /** The agent releasing a PNR; the group ids go into the released-PNR report and may be null. */
    public record Agent(int userId, String alias, int agentType, String agencyCode, Integer agencyGroupId,
                        Integer branchGroupId) {}

    // ---------------------------------------------------------------- time limit

    /**
     * @param gdsPnr picks the booking of the order; without it there is nothing to ask (legacy answered nulls)
     */
    public TimeLimitResponse timeLimit(String orderId, String gdsPnr, String agencyCode) {
        if (orderId == null || orderId.isBlank()) {
            throw new LegacyErrorModelException(400, INVALID_ORDER_ID);
        }
        List<FlightBookRow> books = bookings.flightBooks(orderId);
        if (books.isEmpty() || !owned(books.getFirst(), agencyCode)) {
            throw LegacyErrorModelException.unauthorized();
        }
        BookingRows booking = gdsPnr == null || gdsPnr.isBlank() ? null : books.stream().map(this::rows)
                .filter(b -> gdsPnr.trim().equalsIgnoreCase(supplierPnr(b))).findFirst().orElse(null);
        if (booking == null) {
            return TimeLimitResponse.NONE;
        }
        String supplier = booking.book().supplierName();
        Optional<SupplierRecordConnector> connector = SupplierConnector.find(connectors, supplier);
        if (connector.isEmpty()) {
            // Legacy answered nulls for the suppliers it did not ask, and asked Sabre.
            if (SABRE.equalsIgnoreCase(supplier)) {
                throw new ConflictException(String.format(TIME_LIMIT_NOT_CONNECTED, supplier));
            }
            return TimeLimitResponse.NONE;
        }
        return account(booking).flatMap(account -> connector.get().timeLimit(account, supplierPnr(booking)))
                .orElse(TimeLimitResponse.NONE);
    }

    // ---------------------------------------------------------------- release

    /** Releases the PNR of a voided booking of the agent's own agency. */
    public ActionResponse release(Integer flightId, Agent agent) {
        BookingRows booking = flightId == null ? null : booking(flightId).orElse(null);
        if (booking == null) {
            throw new NotFoundException(String.format(NOT_FOUND, flightId));
        }
        if (!owned(booking.book(), agent.agencyCode())) {
            log.warn("[SupplierRecordService][release] agency={} refused flight={}", agent.agencyCode(), flightId);
            throw LegacyErrorModelException.unauthorized();
        }
        String key = LOCK_PREFIX + flightId;
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, LOCK_TTL))) {
            throw new ConflictException(IN_PROGRESS);
        }
        try {
            // Read again under the lock: another request may just have released it.
            return releaseLocked(booking(flightId).orElse(booking), agent);
        } finally {
            unlock(key, token);
        }
    }

    private ActionResponse releaseLocked(BookingRows booking, Agent agent) {
        FlightBookRow book = booking.book();
        if (!actions.isReleasePnrAllowed(booking)) {
            log.warn("[SupplierRecordService][release] refused, order={} booking={}", book.orderId(),
                    book.bookingRefNo());
            throw new ConflictException(NOT_ALLOWED);
        }
        SupplierRecordConnector connector = SupplierConnector.find(connectors, book.supplierName())
                .orElseThrow(() -> new ConflictException(String.format(NOT_CONNECTED, book.supplierName())));
        Optional<SupplierAccount> account = account(booking);
        if (account.isEmpty()) {
            log.warn("[SupplierRecordService][release] booking={} no credential", book.bookingRefNo());
            return ActionResponse.of(0, FAILED, true);
        }
        log.info("[SupplierRecordService][release] booking={} pnr={} user={}", book.bookingRefNo(),
                supplierPnr(booking), agent.userId());
        String locator = repository.universalRecordLocator(book.id()).orElse(null);
        return switch (connector.release(account.get(), supplierPnr(booking), locator)) {
            case SupplierAnswer.Voided released -> ActionResponse.of(0, record(booking, agent), false);
            case SupplierAnswer.Unknown unknown -> {
                log.error("[SupplierRecordService][release] booking={} pnr={} OUTCOME UNKNOWN ({}): check the PNR at "
                        + "{}", book.bookingRefNo(), supplierPnr(booking), unknown.reason(), book.supplierName());
                noteUnknown(booking, agent);
                yield ActionResponse.of(0, UNKNOWN, true);
            }
            case SupplierAnswer.Refused refused -> {
                log.warn("[SupplierRecordService][release] booking={} refused: {}", book.bookingRefNo(),
                        refused.message());
                yield ActionResponse.of(0, refused.message() == null || refused.message().isBlank() ? FAILED
                        : refused.message(), true);
            }
            case SupplierAnswer.Refunded refunded -> throw new IllegalStateException("not a release answer");
        };
    }

    private String record(BookingRows booking, Agent agent) {
        FlightBookRow book = booking.book();
        try {
            String name = users.findById(agent.userId()).map(User::getFirstName).filter(n -> !n.isBlank())
                    .orElse(agent.alias());
            repository.saveReleased(new ReleasedPnr(book.bookingRefNo(), book.orderId(), supplierPnr(booking), name,
                    book.supplierName(), agent.branchGroupId(), agent.agencyGroupId(), PORTAL), agent.userId(), now());
            return RELEASED;
        } catch (RuntimeException e) {
            log.error("[SupplierRecordService][record] booking={} pnr={} RELEASED BUT NOT RECORDED",
                    book.bookingRefNo(), supplierPnr(booking), e);
            return NOT_RECORDED;
        }
    }

    /** Legacy recorded nothing; the note tells the back office to check. */
    private void noteUnknown(BookingRows booking, Agent agent) {
        FlightBookRow book = booking.book();
        try {
            int orderId = bookings.agentOrder(book.orderId()).orElseThrow().id();
            int status = bookings.productRef(book.bookingRefNo())
                    .map(BookingDetailsRepository.ProductRefRow::agentBookingStatus).orElse(0);
            orders.insertNote(orderId, 0, agent.agentType(), "Release PNR " + supplierPnr(booking)
                            + ": no confirmation from the supplier, check the PNR before releasing it again.",
                    LocalDateTime.now(ZoneOffset.UTC).format(GMT), agent.userId(), status, book.bookingRefNo(), now());
        } catch (RuntimeException e) {
            log.error("[SupplierRecordService][noteUnknown] booking={} note not saved", book.bookingRefNo(), e);
        }
    }

    private void unlock(String key, String token) {
        try {
            redis.execute(UNLOCK, List.of(key), token);
        } catch (RuntimeException e) {
            log.error("[SupplierRecordService][unlock] {} not released, it expires in {}", key, LOCK_TTL, e);
        }
    }

    // ---------------------------------------------------------------- booking

    private Optional<BookingRows> booking(int flightId) {
        return repository.orderId(flightId).map(bookings::flightBooks).orElse(List.of()).stream()
                .filter(b -> b.id() == flightId).findFirst().map(this::rows);
    }

    private BookingRows rows(FlightBookRow book) {
        List<Integer> id = List.of(book.id());
        return new BookingRows(book, bookings.segments(id), bookings.legs(id), bookings.paxSegments(id),
                bookings.invoices(id));
    }

    private static String supplierPnr(BookingRows booking) {
        return booking.segments().isEmpty() ? null : booking.segments().getFirst().spPnr();
    }

    private static boolean owned(FlightBookRow book, String agencyCode) {
        return book.agencyId() != null && !book.agencyId().isBlank() && book.agencyId().equals(agencyCode);
    }

    /** The credential the booking was ticketed (else searched) with, while it is still the agency's. */
    private Optional<SupplierAccount> account(BookingRows booking) {
        int credentialId = booking.credentialId();
        if (!accounts.findAssignedCredentials(booking.book().agencyId(), booking.book().supplierName())
                .contains(credentialId)) {
            log.warn("[SupplierRecordService][account] booking={} credential {} is not the agency's",
                    booking.book().bookingRefNo(), credentialId);
            return Optional.empty();
        }
        return accounts.findAccount(credentialId);
    }

    private static Timestamp now() {
        return new Timestamp(System.currentTimeMillis());
    }
}
