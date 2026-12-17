package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.DailySalesRow;
import com.odeysys.admin.report.repository.DailySalesRepository;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.service.DailySalesService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The daily sales flow around legacy's procedure, which the repository calls as is (and an in-memory database cannot). */
class DailySalesServiceTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();

    private final DailySalesRepository repository = mock(DailySalesRepository.class);
    private final ReportScopeService scopes = mock(ReportScopeService.class);
    private final DailySalesService service = new DailySalesService(repository, scopes);

    private static DailySalesRow line(int n) {
        return new DailySalesRow("Cairo", "Nile", "AGN11", "2026-01-10 10:00:00", "Adult", "Adam", "TK" + n, "GDS", "AIR",
                "Booked", "2026-02-01 08:30:00", "CAI-DXB", 1, "Amadeus", "IATA", 100.0, 110.0, 100.0, 20.0, 0.0, 10.0, 130.0,
                null, null, "Cash", "FB" + n, "ORD" + n);
    }

    @BeforeEach
    void scope() {
        when(scopes.resolve(any(), anyList(), anyList()))
                .thenAnswer(call -> ReportOwners.of(call.getArgument(1), call.getArgument(2)));
        when(repository.findOrganizationId(11)).thenReturn(Optional.of("AGN11"));
        when(repository.findOrganizationId(10)).thenReturn(Optional.of("BRN10"));
        when(repository.find("AGN11", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)))
                .thenReturn(IntStream.rangeClosed(1, 12).mapToObj(DailySalesServiceTest::line).toList());
    }

    @Test
    void pagesTheAgencysLinesInMemory() {
        PaginatedResponse<DailySalesRow> first = service.search(USER, 10, 11, "2026-01-01", "31-01-2026", null, null);
        assertThat(first.payload()).hasSize(10);
        assertThat(first.total()).isEqualTo(12);
        assertThat(service.search(USER, 10, 11, "2026-01-01", "2026-01-31", 2, 10).payload())
                .extracting(DailySalesRow::bookingRef).containsExactly("FB11", "FB12");
        assertThat(service.search(USER, 10, 11, "2026-01-01", "2026-01-31", 3, 10).payload()).isEmpty();
        // agency 0 is none: the branch's own lines
        assertThat(service.search(USER, 10, 0, "2026-01-01", "2026-01-31", 1, 10).total()).isZero();
        verify(repository).find("BRN10", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertThat(service.search(USER, 99, null, "2026-01-01", "2026-01-31", 1, 10).total()).isZero();
    }

    @Test
    void refusesAllBadDatesAndLongRanges() {
        assertThatThrownBy(() -> service.search(USER, ReportOwners.ALL_AGENCIES, null, "2026-01-01", "2026-01-31", 1, 10))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.search(USER, 10, ReportOwners.ALL_AGENCIES, "2026-01-01", "2026-01-31", 1, 10))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.search(USER, 10, 11, "2026/01/01", "2026-01-31", 1, 10))
                .isInstanceOf(BadRequestException.class);
        assertThat(service.search(USER, 10, 11, "2026-01-01", "2026-03-02", 1, 10).total()).isZero(); // 60 days
        assertThatThrownBy(() -> service.search(USER, 10, 11, "2026-01-01", "2026-03-03", 1, 10))
                .isInstanceOf(ConflictException.class).hasMessage("Date range should be less than 60 days");
        verify(repository, never()).findOrganizationId(-11);
    }

    @Test
    void writesEveryLineToTheSheet() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.excel(USER, 10, 11, "2026-01-01", "2026-01-31").writeTo(response, "Daily Sales Report.xlsx");
        String sheet = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals("xl/worksheets/sheet1.xml")) {
                    sheet = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        assertThat(sheet).contains("<mergeCell ref=\"A1:AA1\"/>", ">Refund Commission<", ">Order ID<", "r=\"AA14\"",
                "<c r=\"P3\"><v>100</v></c>");
        assertThat(sheet).doesNotContain("r=\"A15\"");
    }
}
