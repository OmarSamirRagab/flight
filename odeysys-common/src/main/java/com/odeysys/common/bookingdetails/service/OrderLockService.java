package com.odeysys.common.bookingdetails.service;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.OrderRow;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository.ProductRow;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.model.User;
import com.odeysys.common.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.function.Predicate;

/**
 * Takes or releases control of an order, or of one of its bookings: legacy {@code MyBookingDaoImpl.lockUnlockOrderV2}.
 * Each call switches the state.
 */
@Service
@RequiredArgsConstructor
public class OrderLockService {

    static final String INVALID_ORDER_ID = "INVALID ORDER ID";
    static final String HELD_BY_ANOTHER_USER =
            "Another user currently holds the lock. Please try again after the lock is released.";
    static final String BOOKING_LOCKED =
            "Booking reference %s is currently locked. Please try again after the lock is released.";
    static final String ORDER_LOCKED = "You can not release lock of This Order from here..";
    private static final int LOCKED = 1;
    private static final int UNLOCKED = 0;
    /** The super admin may take over anybody's lock. */
    private static final int SUPER_ADMIN = 1;

    private final OrderWorkflowRepository repository;
    private final UserRepository users;
    private final SystemSettingService settings;

    /** Legacy {@code PnrQueryLockResponse}. */
    @JsonPropertyOrder({"lockedBy", "lockedTime", "canReleaseLock", "lockById", "lockDurationMinutes", "locked"})
    public record LockResponse(String lockedBy, Date lockedTime, boolean canReleaseLock, Integer lockById,
                               Integer lockDurationMinutes, boolean locked) {}

    /** For the portal: only an order of the user's agency. */
    @Transactional
    public LockResponse toggle(String orderId, String bookingRefNo, int userId, String agencyCode) {
        return toggle(orderId, bookingRefNo, userId, agency -> agency != null && agency.equals(agencyCode));
    }

    /** For the admin: an order of any agency. The caller has checked that its branch is the user's. */
    @Transactional
    public LockResponse toggleAsAdmin(String orderId, String bookingRefNo, int userId) {
        return toggle(orderId, bookingRefNo, userId, agency -> true);
    }

    private LockResponse toggle(String orderId, String bookingRefNo, int userId, Predicate<String> allowedAgency) {
        if (orderId == null || orderId.isEmpty()) {
            throw new LegacyErrorModelException(400, INVALID_ORDER_ID);
        }
        OrderRow order = repository.lockOrder(orderId).orElseThrow(() ->
                new LegacyErrorModelException(409, String.format(BookingDetailsService.NOT_FOUND, orderId)));
        if (!allowedAgency.test(order.agencyId())) {
            throw LegacyErrorModelException.unauthorized();
        }
        List<ProductRow> products = repository.products(order.id());
        Timestamp now = new Timestamp(System.currentTimeMillis());
        boolean wholeOrder = bookingRefNo == null || bookingRefNo.isEmpty();
        ProductRow product = wholeOrder ? null : products.stream()
                .filter(p -> p.bookingRefNo().equals(bookingRefNo)).findFirst()
                .orElseThrow(LegacyErrorModelException::unauthorized);

        int newStatus;
        if (wholeOrder) {
            checkOrderLock(order, products, userId);
            newStatus = order.lockedStatus() == UNLOCKED ? LOCKED : UNLOCKED;
            products.forEach(p -> repository.updateProductLock(order.id(), p.bookingRefNo(), newStatus, userId, now));
            repository.updateOrderLock(order.id(), newStatus, userId, now);
        } else {
            if (order.lockedStatus() == LOCKED) {
                throw new ConflictException(ORDER_LOCKED);
            }
            newStatus = product.lockedStatus() == UNLOCKED ? LOCKED : UNLOCKED;
            repository.updateProductLock(order.id(), bookingRefNo, newStatus, userId, now);
        }
        boolean locked = newStatus == LOCKED;
        // Once released, another booking of the order may still be under this user's control.
        boolean canRelease = locked || !wholeOrder && products.stream().anyMatch(p -> p != product
                && p.lockedStatus() == LOCKED
                && (p.lockedReleasedBy() == userId || order.lastLockAcquiredBy() == userId));
        return new LockResponse(users.findById(userId).map(User::getFirstName).orElse(null),
                wholeOrder ? order.lastModTime() : product.lastModTime(), canRelease, userId,
                locked ? BookingDetailsService.lockDurationMinutes(settings) : null, locked);
    }

    private static void checkOrderLock(OrderRow order, List<ProductRow> products, int userId) {
        if (userId == SUPER_ADMIN) {
            return;
        }
        if (order.lockedStatus() == LOCKED && order.lastLockAcquiredBy() != userId) {
            throw new ConflictException(HELD_BY_ANOTHER_USER);
        }
        products.stream().filter(p -> p.lockedStatus() == LOCKED && p.lockedReleasedBy() != userId).findFirst()
                .ifPresent(p -> {
                    throw new ConflictException(String.format(BOOKING_LOCKED, p.bookingRefNo()));
                });
    }
}
