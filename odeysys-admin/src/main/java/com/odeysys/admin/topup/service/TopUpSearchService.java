package com.odeysys.admin.topup.service;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.common.repository.EnumValueRepository.EnumValue;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.topup.dto.TopUpRow;
import com.odeysys.admin.topup.dto.TopUpSearchRequest;
import com.odeysys.admin.topup.model.TopUpPaymentType;
import com.odeysys.admin.topup.repository.TopUpSearchRepository;
import com.odeysys.admin.topup.repository.TopUpSearchRepository.Filter;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TopUpSearchService {

    static final String DATES_REQUIRED = "StartDate and EndDate can't be blank.";
    static final String NOT_ONE_DAY = "StartDate and EndDate must be on the same day.";
    static final String ONE_DATE = "StartDate and EndDate must be presented together.";
    static final String WRONG_ORDER = "StartDate must be before EndDate.";
    static final String INVALID_DATE = "Invalid date format. Please use MM/dd/yyyy.";
    static final String TOO_MANY_ROWS = "Too many top-ups for one Excel file. Please choose a shorter period.";

    private static final String STATUS_LIST = "TOP_UP_STATUS";
    private static final int ALL = 5;
    private static final int DEFAULT_DAYS = 14;
    private static final String OFFLINE = "C";
    private static final String ONLINE = "A";
    /** An .xls sheet ends at 65,536 rows. */
    private static final int MAX_EXCEL_ROWS = 65_000;
    private static final List<String> EXCEL_HEADERS = List.of("customerName", "createdBy Agency Staff", "paymentMode",
            "ApproveOrRejectBy", "Amount", "status", "createdDate", "approve/rejectDate", "receiptNo", "payment Type");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private final TopUpSearchRepository topUps;
    private final EnumValueRepository enumValues;

    public List<EnumValue> statuses() {
        return enumValues.findByType(STATUS_LIST);
    }

    public PaginatedResponse<TopUpRow> search(AdminSessionUser user, TopUpSearchRequest request, Integer page, Integer size) {
        return topUps.search(filter(user, request), Page.of(page, size));
    }

    /** Every match, in the legacy layout. */
    public LegacyXls excel(AdminSessionUser user, TopUpSearchRequest request) {
        List<TopUpRow> rows = topUps.search(filter(user, request), Page.of(1, MAX_EXCEL_ROWS + 1)).payload();
        if (rows.size() > MAX_EXCEL_ROWS) {
            throw new BadRequestException(TOO_MANY_ROWS);
        }
        Map<Integer, String> statuses = statuses().stream().collect(Collectors.toMap(EnumValue::code, EnumValue::value));
        LegacyXls xls = new LegacyXls("Agency Credit Limit Report", 10)
                .title("Advanced Credential Report " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                        EXCEL_HEADERS.size(), 3)
                .header(EXCEL_HEADERS);
        rows.forEach(row -> xls.row(Arrays.asList(row.customerName(), row.createdByAgencyStaff(),
                OFFLINE.equals(row.paymentMode()) ? "Offline" : "Online", row.approvedRejectedBy(),
                row.amount() == null ? null : row.amount().toPlainString(), statuses.get(row.status()), row.createdDate(),
                row.approvedRejectedDate(), row.receiptNo(), row.paymentType())));
        return xls;
    }

    private static Filter filter(AdminSessionUser user, TopUpSearchRequest request) {
        LocalDate from = date(request.startDate());
        LocalDate to = date(request.endDate());
        boolean all = request.status() == ALL;
        if (all && (from == null || to == null)) {
            throw new BadRequestException(DATES_REQUIRED);
        }
        if (all && !from.equals(to)) {
            throw new BadRequestException(NOT_ONE_DAY);
        }
        if ((from == null) != (to == null)) {
            throw new BadRequestException(ONE_DATE);
        }
        if (from == null) {
            to = LocalDate.now();
            from = to.minusDays(DEFAULT_DAYS);
        } else if (to.isBefore(from)) {
            throw new BadRequestException(WRONG_ORDER);
        }
        return new Filter(request.status(), from, to, agencies(request.agencyCodes()), text(request.refNo()),
                text(request.receiptNo()), paymentMode(request.paymentMode()), paymentType(request.paymentType()),
                TopUpScope.branchesOfUserId(user));
    }

    private static LocalDate date(String value) {
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text, DATE);
        } catch (DateTimeParseException e) {
            throw new BadRequestException(INVALID_DATE);
        }
    }

    private static List<String> agencies(List<String> codes) {
        return codes == null ? new ArrayList<>() : codes.stream().filter(Objects::nonNull).toList();
    }

    private static TopUpPaymentType paymentType(Integer code) {
        return code == null ? null : TopUpPaymentType.of(code)
                .orElseThrow(() -> new BadRequestException("Invalid payment type: " + code));
    }

    private static String paymentMode(String value) {
        String mode = text(value);
        if (mode == null) {
            return null;
        }
        if (!mode.equalsIgnoreCase(OFFLINE) && !mode.equalsIgnoreCase(ONLINE)) {
            throw new BadRequestException("Invalid mode: " + mode);
        }
        return mode.toUpperCase(Locale.ROOT);
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
