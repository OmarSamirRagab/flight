package com.odeysys.admin.report.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.DailySalesRow;
import com.odeysys.admin.report.repository.DailySalesRepository;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.excel.SimpleXlsx;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The daily sales report of one branch's own bookings or one agency, and its .xlsx (legacy
 * {@code DailySalesReportServiceImpl} and {@code ExcelReportGenerator}), scoped like the other reports.
 */
@Service
@RequiredArgsConstructor
public class DailySalesService {

    static final List<String> HEADERS = List.of("Branch", "Agency Name", "Organization Code", "Booking Time",
            "Passenger Type", "Client Name", "Ticket Number", "GDS PNR", "Airline PNR", "Status", "Travel Date", "Route",
            "Segments Count", "Supplier", "IATA Name", "Net Basic Fare", "Gross Basic Fare", "Total Payable To Supplier",
            "Net Tax", "Discount", "Profit", "Total", "Refund Amount", "Refund Commission", "Payment Type",
            "Booking Reference", "Order ID");

    private final DailySalesRepository repository;
    private final ReportScopeService scopes;

    /** Paged in memory, as legacy: a missing page is the first and a missing size 10. */
    public PaginatedResponse<DailySalesRow> search(AdminSessionUser user, Integer branchId, Integer agencyId, String from,
                                                   String to, Integer page, Integer size) {
        List<DailySalesRow> rows = rows(user, branchId, agencyId, from, to);
        int number = page == null || page < 1 ? 1 : page;
        int length = size == null || size < 1 ? 10 : size;
        long start = (long) (number - 1) * length;
        List<DailySalesRow> part = start >= rows.size() ? List.of()
                : rows.subList((int) start, (int) Math.min(start + length, rows.size()));
        return new PaginatedResponse<>(part, rows.size());
    }

    public SimpleXlsx excel(AdminSessionUser user, Integer branchId, Integer agencyId, String from, String to) {
        List<Integer> widths = HEADERS.stream().map(header -> header.equals("Booking Reference")
                || header.equals("Order ID") ? 35 : 20).toList();
        SimpleXlsx xlsx = new SimpleXlsx("Daily Sales Report", "Daily Sales Report", HEADERS, widths);
        for (DailySalesRow row : rows(user, branchId, agencyId, from, to)) {
            xlsx.row(Arrays.asList(row.branch(), row.agencyName(), row.organizationCode(), row.bookingTime(),
                    row.passengerType(), row.clientName(), row.ticketNumber(), row.gdsPnr(), row.airlinePnr(), row.status(),
                    row.travelDate(), row.route(), row.segmentsCount(), row.supplier(), row.iataName(), row.netBasicFare(),
                    row.grossBasicFare(), row.totalPayableToSupplier(), row.netTax(), row.discount(), row.profit(),
                    row.total(), row.refundAmount(), row.refundCommission(), row.paymentType(), row.bookingRef(),
                    row.orderId()));
        }
        return xlsx;
    }

    /**
     * The agency's lines, or with agency 0 or none the branch's own. "All" (-11) is 403 (legacy: 403 for users limited to
     * branches, 500 for the others).
     */
    private List<DailySalesRow> rows(AdminSessionUser user, Integer branchId, Integer agencyId, String from, String to) {
        boolean agency = agencyId != null && agencyId != 0;
        if (branchId == ReportOwners.ALL_AGENCIES || (agency && agencyId == ReportOwners.ALL_AGENCIES)) {
            throw new ForbiddenException(ReportScopeService.NOT_AUTHORIZED);
        }
        ReportOwners owners = scopes.resolve(user, List.of(branchId), agency ? List.of(agencyId) : List.of());
        int group = agency ? owners.agencyIds().getFirst() : owners.branchIds().getFirst();
        LocalDate start = ReportDays.parse(from);
        LocalDate end = ReportDays.parse(to);
        ReportDays.checkRange(start, end);
        // legacy failed with 500 for a group without organization
        return repository.findOrganizationId(group).map(org -> repository.find(org, start, end))
                .orElse(Collections.emptyList());
    }
}
