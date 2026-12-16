package com.odeysys.portal.quote.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.quotation.serial.LegacySerialReader;
import com.odeysys.common.quotation.serial.LegacySerialReader.Obj;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.dto.OffersResponse;
import com.odeysys.portal.quote.dto.MyQuote;
import com.odeysys.portal.quote.dto.QuoteSearch;
import com.odeysys.portal.quote.repository.MyQuotesRepository;
import com.odeysys.portal.quote.repository.MyQuotesRepository.ProductBlobs;
import com.odeysys.portal.quote.repository.MyQuotesRepository.QuoteRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * {@code POST /v2/booking/myQuotes}: the agency's saved quotes with their flight options. Port of legacy
 * {@code MyQuotesImplement.searchMyQuotes}, {@code QuotationController.quotationSearchResult} and
 * {@code SearchMyQuotesResult}. The flight options legacy stored as Java-serialized objects are read as data by
 * {@link LegacySerialReader} (never with {@code ObjectInputStream}); a blob that cannot be read leaves that option out,
 * as legacy did when its deserialization failed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MyQuotesService {

    /** Legacy {@code QuotationController.validateGenericFieldResult} e-mail check. */
    private static final Pattern EMAIL = Pattern.compile("^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@((\\[[0-9]{1,3}\\.[0-9]{1,3}"
            + "\\.[0-9]{1,3}\\.[0-9]{1,3}\\])|(([a-zA-Z\\-0-9]+\\.)+[a-zA-Z]{2,}))$");
    private static final DateTimeFormatter REQUEST_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final MyQuotesRepository repository;
    private final SavedOfferMapper offerMapper;

    public PaginatedResponse<MyQuote> search(PortalSessionUser user, QuoteSearch search, Integer page, Integer size) {
        if (search.email() != null && !search.email().trim().isEmpty()
                && (!EMAIL.matcher(search.email()).matches() || search.email().length() > 100)) {
            // Legacy found the e-mail invalid and then failed with a 500; no quote matches instead.
            return new PaginatedResponse<>(List.of(), 0);
        }
        LocalDate from = null;
        LocalDate to = null;
        if (notBlank(search.fromDate()) && notBlank(search.toDate())) {
            from = parse(search.fromDate());
            to = parse(search.toDate());
        }
        // Legacy: every staff position except agency admin (0) sees only its own quotes.
        Integer createdBy = user.getAgentType() != 0 ? user.getUserId() : null;
        String agencyId = user.getAgentId();
        long total = repository.count(agencyId, search, from, to, createdBy);
        int pageNo = page == null ? 0 : page;
        int pageSize = pageNo > 0 && size != null && size > 0 ? size : 0;
        List<QuoteRow> rows = repository.find(agencyId, search, from, to, createdBy, pageNo, pageSize);
        Map<String, List<ProductBlobs>> products = repository.findProducts(
                rows.stream().map(QuoteRow::quotationId).toList());

        List<MyQuote> quotes = new ArrayList<>();
        for (QuoteRow row : rows) {
            quotes.add(quote(row, products.getOrDefault(row.quotationId(), List.of())));
        }
        return new PaginatedResponse<>(quotes, total);
    }

    private MyQuote quote(QuoteRow row, List<ProductBlobs> products) {
        String tripType = "";
        SavedOfferMapper.PaxCounts pax = new SavedOfferMapper.PaxCounts(0, 0, 0);
        Obj widget = row.quotationType() == 0 ? read(row.flightWidget(), row.quotationId(), "FLIGHT_WIDGET") : null;
        if (widget != null && widget.get("tripType") != null) {
            tripType = widget.get("tripType").toString();
            pax = new SavedOfferMapper.PaxCounts(count(widget, "noOfAdults"), count(widget, "noOfChilds"),
                    count(widget, "noOfInfants"));
        }
        List<OffersResponse> flights = new ArrayList<>();
        boolean roundTrip = "RoundTrip".equalsIgnoreCase(tripType);
        List<Obj> options = new ArrayList<>();
        for (ProductBlobs product : products) {
            // Legacy: the one-way blob when present, else the round-trip one; each list takes only its own kind.
            if (product.flightOption() != null) {
                Obj option = read(product.flightOption(), row.quotationId(), "FLIGHTOPTION");
                if (!roundTrip && option != null) {
                    options.add(option);
                }
            } else if (product.roundTripOption() != null) {
                Obj option = read(product.roundTripOption(), row.quotationId(), "ROUNDTRIP_FLIGHTOPTION");
                if (roundTrip && option != null) {
                    options.add(option);
                }
            }
        }
        if (!options.isEmpty()) {
            flights.add(roundTrip ? offerMapper.roundTrip(options, pax) : offerMapper.oneWay(options, tripType, pax));
        }
        return new MyQuote(row.quotationId(), row.remark(), row.clientName(), row.clientCompany(),
                row.mobileNo() == null ? "" : row.mobileNo(), row.clientEmail(),
                row.creationTime() == null ? "" : Timestamp.valueOf(row.creationTime()).toString(),
                row.travelDate() == null ? "" : Timestamp.valueOf(row.travelDate().atStartOfDay()).toString(),
                row.agencyName(), row.status(), 0, tripType, row.totalPrice(), row.currency(), row.saveFrom(),
                row.createdBy(), flights);
    }

    private static Obj read(byte[] blob, String quotationId, String column) {
        if (blob == null) {
            return null;
        }
        try {
            return LegacySerialReader.read(blob) instanceof Obj obj ? obj : null;
        } catch (LegacySerialReader.UnreadableException e) {
            log.warn("[MyQuotesService][read] quote={} {} not readable: {}", quotationId, column, e.getMessage());
            return null;
        }
    }

    /** Legacy {@code Integer.valueOf} of the widget's text counts; text that is not a number counts 0. */
    private static int count(Obj widget, String name) {
        Object value = widget.get(name);
        if (value == null || value.toString().trim().isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value.trim(), REQUEST_DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Invalid date format. Expected dd/MM/yyyy.");
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
