package com.odeysys.admin.booking.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.booking.dto.BookingSearchRequest;
import com.odeysys.admin.booking.dto.BookingSearchRow;
import com.odeysys.admin.booking.repository.BookingSearchRepository;
import com.odeysys.admin.booking.repository.BookingSearchRepository.OrderRow;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.bookingdetails.service.OrderLockService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Finds the orders of the user's branches and takes or releases their lock. Port of legacy
 * {@code BookingSearchApplicationServiceImpl}, {@code SearchBookingMapper} and the admin's {@code lockUnlockStatus}.
 */
@Service
@RequiredArgsConstructor
public class BookingSearchService {

    static final String BAD_DAY = "Please choose valid booking dates (MM/dd/yyyy).";
    static final String RANGE_TOO_LONG = "Please choose booking dates less than a year apart.";
    static final String BRANCH_REQUIRED = "Please choose a branch.";
    static final String INVALID_ORDER_ID = "INVALID ORDER ID";
    static final String ORDER_NOT_FOUND = "Order not found.";

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final int DEFAULT_SIZE = 10;
    private static final int ANY = -1;
    private static final int ACTIVE = 1;

    private final BookingSearchRepository repository;
    private final BranchService branches;
    private final EnumValueRepository enums;
    private final OrderLockService locks;

    /** Pages count from 1; 10 a page unless told. */
    public PaginatedResponse<BookingSearchRow> search(AdminSessionUser user, BookingSearchRequest request, Integer page,
                                                      Integer size) {
        LocalDate from = day(request.startDate());
        LocalDate to = day(request.endDate());
        if (!to.isBefore(from.plusYears(1))) {
            throw new BadRequestException(RANGE_TOO_LONG);
        }
        List<String> branchCodes = branchCodes(user, request);
        Page part = Page.of(page == null || page < 1 ? 1 : page, size == null || size < 1 ? DEFAULT_SIZE : size);
        return new PaginatedResponse<>(
                repository.find(request, branchCodes, from, to, part).stream().map(BookingSearchService::row).toList(),
                repository.count(request, branchCodes, from, to));
    }

    public List<IdName> paymentStatuses() {
        return statuses("PAYMENT_STATUS");
    }

    public List<IdName> bookingStatuses() {
        return statuses("AGENT_BOOKING_STATUS");
    }

    /** Switches the lock of the order, or of one of its bookings. */
    public OrderLockService.LockResponse lockUnlock(AdminSessionUser user, String orderId, String bookingRefId) {
        if (orderId == null || orderId.isBlank()) {
            throw new BadRequestException(INVALID_ORDER_ID);
        }
        String branch = repository.findBranchCode(orderId).orElseThrow(() -> new NotFoundException(ORDER_NOT_FOUND));
        if (branches.branches(user, ANY).stream().noneMatch(own -> branch.equals(own.code()))) {
            throw new NotFoundException(ORDER_NOT_FOUND);
        }
        return locks.toggleAsAdmin(orderId, bookingRefId, user.getUserId());
    }

    /** The form's branch; with a PNR, booking reference, ticket or order id every active branch of the user, as legacy. */
    private List<String> branchCodes(AdminSessionUser user, BookingSearchRequest request) {
        if (Stream.of(request.airlinePNR(), request.bookingRef(), request.ticketNo(), request.orderId())
                .anyMatch(value -> value != null && !value.isBlank())) {
            return branches.branches(user, ACTIVE).stream().map(BranchOption::code).toList();
        }
        if (request.branchId() == null) {
            throw new BadRequestException(BRANCH_REQUIRED);
        }
        return List.of(branches.branches(user, ANY).stream().filter(own -> own.id() == request.branchId()).findFirst()
                .orElseThrow(() -> new ForbiddenException(ReportScopeService.NOT_AUTHORIZED)).code());
    }

    private List<IdName> statuses(String type) {
        return enums.findByType(type).stream().map(value -> new IdName(value.code(), value.value())).toList();
    }

    private static LocalDate day(String text) {
        try {
            return LocalDate.parse(text.trim(), DAY);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(BAD_DAY);
        }
    }

    private static BookingSearchRow row(OrderRow order) {
        return new BookingSearchRow(order.orderId(), text(order.branchName()), text(order.agencyName()), text(order.clientName()),
                order.created().toString(), loginName(order.creatorAlias()), order.lockStatus(), order.lockHolder());
    }

    /** An agent's login is {@code AGN12:name@example.com}. */
    private static String loginName(String alias) {
        if (alias == null) {
            return "";
        }
        int colon = alias.startsWith("AGN") ? alias.indexOf(':') : -1;
        return alias.substring(colon + 1).trim();
    }

    private static String text(String value) {
        return Objects.requireNonNullElse(value, "");
    }
}
