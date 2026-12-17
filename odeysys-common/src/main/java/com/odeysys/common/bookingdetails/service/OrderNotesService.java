package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.DepartureRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.OrderRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.ProductRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.RuleHours;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The agent's requests on a booking (amend, cancel, refund, void), written as order notes that put the order in the
 * back-office queue: legacy {@code MyBookingService.sendLogNotesCheck}, {@code sendLogNotes} and
 * {@code updateSendLogNotes}.
 */
@Service
@RequiredArgsConstructor
public class OrderNotesService {

    static final String BOOKING_REFERENCE_REQUIRED = "Booking Reference is required";
    static final String HOURS_NOT_MAPPED = "Cancellation request hours not mapped so it is not allowed!!";
    static final String TIME_LIMIT_PASSED =
            "Cancellation request is not allowed as cancellation time limit of %d hrs is passed";
    private static final int CANCELLATION = 10;
    private static final int REFUND = 12;
    /** Operation type to the agent booking status of the queue. */
    private static final Map<Integer, Integer> QUEUE_STATUS = Map.of(CANCELLATION, 12, 11, 13, REFUND, 14, 13, 15);
    /** Order types that may hold a flight booking. */
    private static final Set<Integer> FLIGHT_ORDER_TYPES = Set.of(0, 9, 11, 24);
    private static final DateTimeFormatter DEPARTURE = DateTimeFormatter.ofPattern("uuuu-M-d H:m[:s]");
    /** {@code Date.toGMTString()}. */
    private static final DateTimeFormatter GMT = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm:ss 'GMT'", Locale.US);

    private final OrderWorkflowRepository repository;

    /** The logged-in agent. */
    public record Agent(int userId, int agentType, String agencyCode, String countryId) {}

    /**
     * Writes one note per booking and queues the order.
     *
     * @return the reason the request is refused, empty when the notes were written
     */
    @Transactional
    public Optional<String> add(Integer contentId, List<String> bookingRefs, Integer operationType, String text,
                                Agent agent) {
        if (bookingRefs == null || bookingRefs.isEmpty()) {
            throw new LegacyErrorModelException(400, BOOKING_REFERENCE_REQUIRED);
        }
        OrderRow order = ownOrder(contentId, agent);
        List<ProductRow> products = bookingRefs.stream().distinct().map(ref -> product(order, ref)).toList();
        int operation = operationType == null ? 0 : operationType;
        if ((operation == CANCELLATION || operation == REFUND) && FLIGHT_ORDER_TYPES.contains(order.orderType())) {
            Optional<String> refusal = refusal(
                    repository.departures(order.orderId(), products.getFirst().bookingRefNo()), agent.countryId(),
                    LocalDateTime.now());
            if (refusal.isPresent()) {
                return refusal;
            }
        }
        Timestamp now = new Timestamp(System.currentTimeMillis());
        String timeGmt = LocalDateTime.now(ZoneOffset.UTC).format(GMT);
        int status = QUEUE_STATUS.getOrDefault(operation, 0);
        for (ProductRow product : products) {
            String ref = product.bookingRefNo();
            repository.insertNote(order.id(), operation, agent.agentType(), text, timeGmt, agent.userId(), status, ref,
                    now);
            repository.insertQueueHistory(order.id(), ref, status, agent.userId(), now);
            repository.updateProductStatus(order.id(), ref, product.agentBookingStatus(), status,
                    order.bookingStatus(), agent.userId(), now);
        }
        repository.queueOrder(order.id(), status, now);
        return Optional.empty();
    }

    /**
     * Withdraws a requested note and gives the booking its earlier agent status back.
     *
     * @return false when the order has no notes
     */
    @Transactional
    public boolean withdraw(Integer contentId, Integer noteId, String bookingRefNo, Agent agent) {
        OrderRow order = ownOrder(contentId, agent);
        ProductRow product = product(order, bookingRefNo);
        if (!repository.hasNotes(order.id())) {
            return false;
        }
        // A note already handled or withdrawn changes nothing: legacy would reset the booking's status again.
        if (noteId != null
                && repository.closeNote(order.id(), noteId, product.bookingRefNo(), agent.userId())) {
            Timestamp now = new Timestamp(System.currentTimeMillis());
            int earlier = product.preAgentBookingStatus();
            repository.updateProductStatus(order.id(), product.bookingRefNo(), earlier, earlier, earlier,
                    agent.userId(), now);
            repository.touchOrder(order.id(), now);
            repository.insertQueueHistory(order.id(), product.bookingRefNo(), earlier, agent.userId(), now);
        }
        return true;
    }

    private OrderRow ownOrder(Integer contentId, Agent agent) {
        return Optional.ofNullable(contentId).flatMap(repository::lockOrder)
                .filter(o -> o.agencyId() != null && o.agencyId().equals(agent.agencyCode()))
                .orElseThrow(LegacyErrorModelException::unauthorized);
    }

    private ProductRow product(OrderRow order, String bookingRefNo) {
        return repository.products(order.id()).stream()
                .filter(p -> bookingRefNo != null && p.bookingRefNo().trim().equalsIgnoreCase(bookingRefNo.trim()))
                .findFirst().orElseThrow(LegacyErrorModelException::unauthorized);
    }

    /**
     * Every journey must leave at least the airline's cancellation hours from now. Legacy applies {@code INT_VALUE} to
     * domestic journeys and {@code DOM_VALUE} to international ones; kept, since the rules in use were entered with
     * it. A journey without a rule keeps the hours of the one before.
     */
    Optional<String> refusal(List<DepartureRow> departures, String countryId, LocalDateTime now) {
        if (departures.isEmpty()) {
            return Optional.empty();
        }
        int hours = 0;
        boolean inTime = true;
        for (DepartureRow departure : departures) {
            hours = hours(departure, countryId).orElse(hours);
            if (inTime && hours > 0 && departure.date() != null) {
                inTime = hoursUntil(departure, now) >= hours;
            }
        }
        if (hours == 0) {
            return Optional.of(HOURS_NOT_MAPPED);
        }
        return inTime ? Optional.empty() : Optional.of(String.format(TIME_LIMIT_PASSED, hours));
    }

    private Optional<Integer> hours(DepartureRow departure, String countryId) {
        Optional<Integer> from = repository.airportCountryId(departure.origin());
        Optional<Integer> to = repository.airportCountryId(departure.destination());
        if (from.isEmpty() || to.isEmpty()) {
            return Optional.empty();
        }
        Optional<RuleHours> rule = repository.cancellationHours(departure.marketingCarrier(), countryId);
        return rule.map(r -> from.equals(to) ? r.international() : r.domestic()).flatMap(value -> {
            try {
                return Optional.of(Integer.parseInt(value.trim()));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        });
    }

    /** Whole hours; 0 for a date that cannot be read, so the request is refused. */
    private static long hoursUntil(DepartureRow departure, LocalDateTime now) {
        try {
            return Duration.between(now, LocalDateTime.parse(departure.date() + " " + departure.time(), DEPARTURE))
                    .toHours();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }
}
