package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.LedgerRequest;
import com.odeysys.admin.report.dto.LedgerRow;
import com.odeysys.admin.report.repository.LedgerRepository;
import com.odeysys.admin.report.repository.LedgerRepository.Line;
import com.odeysys.admin.report.repository.LedgerRepository.Result;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.LedgerService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.legacy.LegacyMessageException;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The AR ledger's checks and procedure choice; the procedures themselves need MySQL. */
class LedgerServiceTest {

    private static final AdminSessionUser ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser STAFF = AdminSessionUser.builder().userId(6).userType(4).userAlias("staff").build();
    private static final LocalDateTime FROM = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime TO = LocalDateTime.of(2026, 1, 31, 23, 59, 59);

    private final LedgerRepository repository = mock(LedgerRepository.class);
    private final ReportScopeService scopes = mock(ReportScopeService.class);
    private final ReportScopeRepository scopeRepository = mock(ReportScopeRepository.class);
    private final LedgerService service = new LedgerService(repository, scopes, scopeRepository);

    private static final Line START = new Line(null, "Nile", "AGN11", null, null, null, null, null, null, "Start Balance",
            null, null, new BigDecimal("0.000"), new BigDecimal("0.000"), new BigDecimal("-1500.000"), null);
    private static final Line FLIGHT = new Line("2026-01-10 10:22:33", "Nile", "AGN11", "P1", "A1", "ORD1", "FB1",
            "Amadeus", "IATA", "Flight", "JOHN SMITH-JANE AL-SAYED", "0771-0772", new BigDecimal("250.500"),
            new BigDecimal("0.000"), new BigDecimal("-1750.500"), "EGP");

    private static LedgerRequest request(int branch, Integer agency, String from, String to) {
        return new LedgerRequest(branch, agency, from, to);
    }

    @BeforeEach
    void organizations() {
        when(scopes.resolve(any(), anyList(), anyList()))
                .thenAnswer(call -> call.getArgument(0) == STAFF
                        ? new ReportOwners(List.of(20), call.getArgument(2))
                        : ReportOwners.of(call.getArgument(1), call.getArgument(2)));
        when(scopeRepository.findOrganizationCodes(List.of(10), 2)).thenReturn(List.of("BRN10"));
        when(scopeRepository.findOrganizationCodes(List.of(11), 3)).thenReturn(List.of("AGN11"));
        Result result = new Result(List.of(START, FLIGHT), 2);
        when(repository.organization(anyString(), any(), any(), anyInt(), anyInt())).thenReturn(result);
        when(repository.branchAgencies(anyString(), any(), any(), anyInt(), anyInt())).thenReturn(result);
        when(repository.allOrganizations(any(), any(), anyInt(), anyInt())).thenReturn(result);
    }

    @Test
    void readsTheAgencysLedgerAsLegacy() {
        PaginatedResponse<LedgerRow> page = service.search(ADMIN, request(10, 11, "2026-01-01", "2026-01-31"), 2, 10);

        verify(repository).organization("AGN11", FROM, TO, 10, 10);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.payload().get(0).passengers()).isEmpty();
        assertThat(page.payload().get(1)).isEqualTo(new LedgerRow("2026-01-10 10:22:33", "AGN11", "Nile", "P1", "A1",
                "FB1", "Amadeus", "IATA", "ORD1", "Flight", new BigDecimal("250.500"), new BigDecimal("0.000"),
                new BigDecimal("-1750.500"), "EGP", List.of("JOHN SMITH", "JANE AL", "SAYED"), List.of("0771", "0772")));
    }

    @Test
    void choosesTheProcedureBySelection() {
        service.search(ADMIN, request(10, null, "2026-01-01", "2026-01-31"), null, null);
        verify(repository).organization("BRN10", FROM, TO, -1, -1);
        service.search(ADMIN, request(10, -11, "2026-01-01", "2026-01-05"), 1, 10);
        verify(repository).branchAgencies("BRN10", FROM, LocalDateTime.of(2026, 1, 5, 23, 59, 59), 10, 0);
        service.search(ADMIN, request(-11, 99, "2026-01-01", "2026-01-01"), 1, 10);
        verify(repository).allOrganizations(FROM, LocalDateTime.of(2026, 1, 1, 23, 59, 59), 10, 0);
    }

    @Test
    void answersLegacysMessages() {
        assertThat(message(() -> service.search(ADMIN, request(10, 11, "2026-01-01", "2026-01-31"), 1, null)))
                .isEqualTo("Invalid pagination values.");
        assertThat(message(() -> service.search(ADMIN, request(10, 11, "2026-01-01", "2026-01-31"), 0, 10)))
                .isEqualTo("Invalid pagination values.");
        assertThat(message(() -> service.search(ADMIN, request(0, 11, "2026-01-01", "2026-01-31"), 1, 10)))
                .isEqualTo("Invalid branch id value.");
        assertThat(message(() -> service.search(ADMIN, request(-11, -5, "2026-01-01", "2026-01-01"), 1, 10)))
                .isEqualTo("Invalid agency id value.");
        assertThat(message(() -> service.search(ADMIN, request(10, 11, "2026-02-30", "2026-03-01"), 1, 10)))
                .isEqualTo("Invalid date format. Expected yyyy-MM-dd.");
        assertThat(message(() -> service.search(ADMIN, request(10, 11, "2026-01-01", "2026-03-02"), 1, 10)))
                .isEqualTo("The difference between the 'Invoice From Date' and the 'Invoice To Date' should not exceed 60 days.");
        assertThat(message(() -> service.search(ADMIN, request(10, -11, "2026-01-01", "2026-01-06"), 1, 10)))
                .endsWith("exceed 5 days.");
        assertThat(message(() -> service.search(ADMIN, request(-11, null, "2026-01-01", "2026-01-02"), 1, 10)))
                .endsWith("exceed 1 days.");
        assertThat(message(() -> service.search(ADMIN, request(10, 11, "2026-01-31", "2026-01-01"), 1, 10)))
                .endsWith("exceed 60 days.");
        assertThat(message(() -> service.search(ADMIN, request(10, 12, "2026-01-01", "2026-01-31"), 1, 10)))
                .isEqualTo("Invalid branch id or agency id.");
        verifyNoInteractions(repository);
    }

    @Test
    void keepsEveryOrganizationForUsersNotLimitedToBranches() {
        assertThatThrownBy(() -> service.search(STAFF, request(-11, null, "2026-01-01", "2026-01-01"), 1, 10))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void writesLegacysSheetWithTheJoinedNames() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.excel(ADMIN, request(10, 11, "2026-01-01", "2026-01-31")).writeTo(response, "Ledger Report.xlsx");

        verify(repository).organization("AGN11", FROM, TO, -1, -1);
        String sheet = entry(response.getContentAsByteArray(), "xl/worksheets/sheet1.xml");
        assertThat(sheet).contains("Ledger Report", "Organization Code", "Tickets Numbers", "JOHN SMITH-JANE AL-SAYED",
                "0771-0772", "<mergeCell ref=\"A1:P1\"/>", "<v>250.5</v>", "<v>-1750.5</v>");
        assertThat(sheet).containsPattern("<col min=\"6\" max=\"6\" width=\"35");
    }

    private static String message(Runnable call) {
        try {
            call.run();
        } catch (LegacyMessageException e) {
            assertThat(e.getStatus()).isEqualTo(400);
            return e.getMessage();
        }
        throw new AssertionError("no error");
    }

    private static String entry(byte[] zip, String name) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                if (entry.getName().equals(name)) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("no " + name);
    }
}
