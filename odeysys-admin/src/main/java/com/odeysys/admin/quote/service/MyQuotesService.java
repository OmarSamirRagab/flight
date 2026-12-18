package com.odeysys.admin.quote.service;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.quote.dto.MyQuote;
import com.odeysys.admin.quote.dto.MyQuotesRequest;
import com.odeysys.admin.quote.dto.RejectQuoteRequest;
import com.odeysys.admin.quote.repository.MyQuotesRepository;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.admin.report.repository.QuotationReportRepository;
import com.odeysys.admin.report.repository.QuotationReportRepository.Filter;
import com.odeysys.admin.report.repository.QuotationReportRepository.QuoteRaw;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.service.QuotationReportService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.quotation.SavedQuoteFlights;
import com.odeysys.common.quotation.SavedQuoteFlights.Flights;
import com.odeysys.common.quotation.SavedQuoteFlights.ProductBlobs;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * The quotes a branch saved for its clients, with their flights (legacy admin {@code MyQuotesImplement}): the quotation
 * report's search without its periods, limited to the user's branches like the reports.
 */
@Service
@RequiredArgsConstructor
public class MyQuotesService {

    /** In the order of the page's list, which counts from 1. */
    private static final List<String> REJECT_REASONS = List.of("Changes & new quote issued", "Cost", "No response",
            "Options not suitable", "Trip cancelled", "Other");
    /** The report's duration that uses only the from and to days. */
    private static final int BY_DATES = 3;
    private static final int DEFAULT_SIZE = 10;

    private final QuotationReportRepository quotes;
    private final MyQuotesRepository myQuotes;
    private final ReportScopeService scopes;
    private final SavedQuoteFlights savedFlights;

    /** Pages count from 1; the first one, of 10 quotes, when not given. */
    public PaginatedResponse<MyQuote> search(AdminSessionUser user, MyQuotesRequest request, Integer page, Integer size) {
        Filter filter = filter(user, request);
        QuotationReportRequest search = search(request);
        List<QuoteRaw> rows = quotes.find(search, filter,
                Page.of(page == null || page < 1 ? 1 : page, size == null || size < 1 ? DEFAULT_SIZE : size));
        Map<String, List<ProductBlobs>> products = savedFlights.findProducts(rows.stream().map(QuoteRaw::quotationId).toList());
        return new PaginatedResponse<>(rows.stream().map(row -> quote(row, products.get(row.quotationId()))).toList(),
                quotes.count(search, filter));
    }

    /** Every match. */
    public LegacyXls excel(AdminSessionUser user, MyQuotesRequest request) {
        return QuotationReportService.sheet(quotes.find(search(request), filter(user, request), Page.of(null, null)));
    }

    public void reject(AdminSessionUser user, String quotationId, RejectQuoteRequest request) {
        String reason = REJECT_REASONS.get(request.remarks() - 1);
        if (!myQuotes.updateStatus(quotationId, request.status(), reason, AgencyScope.of(user))) {
            throw new NotFoundException("Quote " + quotationId + " not found.");
        }
    }

    private Filter filter(AdminSessionUser user, MyQuotesRequest request) {
        boolean oneAgency = request.agencyId() != null && request.agencyId() != 0;
        ReportOwners owners = scopes.resolve(user, List.of(request.branchId()),
                oneAgency ? List.of(request.agencyId()) : List.of());
        return new Filter(owners.branchIds(), oneAgency ? owners.agencyIds() : null,
                QuotationReportService.day(request.fromDate()), QuotationReportService.day(request.toDate()));
    }

    private static QuotationReportRequest search(MyQuotesRequest request) {
        return new QuotationReportRequest(request.branchId(), null, request.quotesNo(), request.name(), request.companyName(),
                request.email(), request.dateType(), request.fromDate(), request.toDate(), null, BY_DATES,
                request.quoteStatusValue());
    }

    private MyQuote quote(QuoteRaw row, List<ProductBlobs> products) {
        Flights flights = savedFlights.read(row.quotationId(), row.type(), row.flightWidget(), products);
        return new MyQuote(row.branchId(), row.agencyId(), row.remark(), row.quotationId(), row.clientName(), row.company(),
                row.mobileNo() == null ? "" : row.mobileNo(), row.email(), QuotationReportService.text(row.created()),
                QuotationReportService.text(row.travel()), row.agencyName(), row.status(), 0, flights.tripType(), row.price(),
                row.currency(), row.savedFrom(), row.createdBy(), flights.offers());
    }
}
