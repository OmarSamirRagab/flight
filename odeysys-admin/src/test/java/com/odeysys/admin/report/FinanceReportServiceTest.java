package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.FinanceReportRequest;
import com.odeysys.admin.report.dto.FinanceReportRow;
import com.odeysys.admin.report.repository.FinanceReportRepository;
import com.odeysys.admin.report.repository.FinanceReportRepository.Call;
import com.odeysys.admin.report.repository.FinanceReportRepository.Result;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.FinanceReportService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The finance report around legacy's procedure, which the repository calls as is (and an in-memory database cannot). */
class FinanceReportServiceTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(7).userType(1).userAlias("root").build();

    private final FinanceReportRepository repository = mock(FinanceReportRepository.class);
    private final ReportScopeService scopes = mock(ReportScopeService.class);
    private final ReportScopeRepository scopeRepository = mock(ReportScopeRepository.class);
    private final FinanceReportService service = new FinanceReportService(repository, scopes, scopeRepository, JsonMapper.builder().build());

    private static FinanceReportRequest request(List<Integer> branches, List<Integer> agencies, int dateType) {
        return new FinanceReportRequest(branches, agencies, null, dateType, "2026-01-01", "2026-01-31", null, null, null, null,
                null, null, null, null, null, null, null);
    }

    /** A procedure row: text columns "c<i>", the numbers and dates as the driver gives them. */
    private static Object[] row() {
        Object[] row = new Object[65];
        for (int i = 0; i < row.length; i++) {
            row[i] = "c" + i;
        }
        row[1] = "Adam \"Ace\" Doe";
        row[10] = null;
        row[11] = LocalDateTime.of(2026, 1, 10, 10, 22, 33);
        row[12] = Date.valueOf("2026-02-01");
        row[21] = 3L;
        for (int i : new int[]{27, 28, 29, 30, 33, 39, 43}) {
            row[i] = 1234.5;
        }
        row[31] = 0;
        row[32] = "130.00";
        row[34] = 0;
        row[35] = 0;
        row[36] = new BigDecimal("12.50");
        row[37] = 0;
        row[38] = 0;
        row[44] = new BigDecimal("10000000");
        row[41] = Date.valueOf("2026-01-10");
        row[51] = "null";
        row[53] = 0;
        row[58] = 2L;
        row[61] = "[{\"CATEGORY_ID\":1,\"CATEGORY_NAME\":\"Tier\",\"ASSIGNED_ATTRIBUTES\":[{\"CATEGORY_ATTRIBUTE_ID\":11,"
                + "\"ATTRIBUTE_NAME\":\"Gold\"},{\"CATEGORY_ATTRIBUTE_ID\":12,\"ATTRIBUTE_NAME\":\"Silver\"}]}]";
        row[62] = null;
        row[64] = null;
        return row;
    }

    @BeforeEach
    void scope() {
        when(scopes.resolve(any(), anyList(), anyList()))
                .thenAnswer(call -> ReportOwners.of(call.getArgument(1), call.getArgument(2)));
        when(scopeRepository.findOrganizationCodes(List.of(10), 2)).thenReturn(List.of("BRN10", "BRN10B"));
        when(scopeRepository.findOrganizationCodes(List.of(11, 12), 3)).thenReturn(List.of("AGN11", "AGN12"));
        when(repository.run(any())).thenReturn(new Result(List.<Object[]>of(row()), 31, List.of("Tier", "Region")));
    }

    @Test
    void searchesAPageAsLegacyWroteIt() {
        PaginatedResponse<FinanceReportRow> page = service.search(USER, request(List.of(10), List.of(11, 12), 0), 3, 20);

        ArgumentCaptor<Call> call = ArgumentCaptor.forClass(Call.class);
        verify(repository).run(call.capture());
        assertThat(call.getValue()).isEqualTo(new Call(false, "2026-01-01 00:00:00", "2026-01-31 23:59:59", "BRN10,BRN10B",
                "AGN11,AGN12", 20, 40, "WebDisplay", 7));
        assertThat(page.total()).isEqualTo(31);
        assertThat(page.payload()).containsExactly(new FinanceReportRow("c45", "c46", "c57", "c42", "Adam \"Ace\" Doe",
                "2026-01-10 10:22:33.0", "2026-02-01", 2, "c48", "c25", 0, 1, "", "c47", "null", "c63"));
    }

    @Test
    void asksForAllAgenciesOrTheBranchesOwnAndDefaultsThePage() {
        service.search(USER, request(List.of(10), List.of(-11), 1), null, null);
        service.search(USER, request(List.of(10), List.of(), 0), 0, 0);

        ArgumentCaptor<Call> call = ArgumentCaptor.forClass(Call.class);
        verify(repository, org.mockito.Mockito.times(2)).run(call.capture());
        assertThat(call.getAllValues().get(0)).isEqualTo(new Call(true, "2026-01-01 00:00:00", "2026-01-31 23:59:59",
                "BRN10,BRN10B", "ALL", 10, 0, "WebDisplay", 7));
        assertThat(call.getAllValues().get(1).agencyCodes()).isNull();
    }

    @Test
    void reportsNothingWithoutAnOrganizationCode() {
        assertThat(service.search(USER, request(List.of(99), List.of(), 0), 1, 10).payload()).isEmpty();
        assertThat(service.search(USER, request(List.of(10), List.of(98), 0), 1, 10).total()).isZero();
        verify(repository, never()).run(any());
    }

    @Test
    void downloadsEveryRowAsAZippedCsv() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.download(USER, request(List.of(10), List.of(11, 12), 0), response);

        ArgumentCaptor<Call> call = ArgumentCaptor.forClass(Call.class);
        verify(repository).run(call.capture());
        assertThat(call.getValue().limit()).isNull();
        assertThat(call.getValue().offset()).isNull();
        assertThat(call.getValue().actionType()).isEqualTo("Excel");
        assertThat(response.getContentType()).isEqualTo("application/zip");
        assertThat(response.getHeader("Content-Disposition")).isEqualTo("attachment; filename=Finance_Report.zip");

        List<String> lines = csv(response.getContentAsByteArray());
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).startsWith("\"Title\",\"Passenger Type\",\"Client Name\",")
                .contains("\"Agency Code\",\"Tier\",\"Region\",\"Employee User Name\"")
                .endsWith("\"City Name\",\"Refund Mode\"");
        assertThat(lines.get(0).split("\",\"")).hasSize(62);
        String values = lines.get(1);
        assertThat(values).startsWith("\"c0\",\"c60\",\"Adam \"\"Ace\"\" Doe\",\"c2\"")
                .contains("\"c9\",\"null\",\"2026-01-10 10:22:33.0\",\"2026-02-01\",\"c13\"")
                .contains("\"c20\",\"3\",\"c22\"")
                .contains("\"c26\",\"1234.5\",\"1234.5\",\"1234.5\",\"1234.5\",\"0.0\",\"130.00\",\"1234.5\",\"0.0\",\"0.0\","
                        + "\"12.5\",\"0.0\",\"0.0\",\"1234.5\",\"c40\",\"2026-01-10\",\"c42\",\"null\",\"1234.5\",\"1.0E7\","
                        + "\"c45\",\"c46\",\"c47\",\"Gold- Silver\",\"\",\"c48\",\"c49\",\"c50\",\"\",\"c52\",\"0.0\",\"\","
                        + "\"c54\",\"c55\",\"c63\"");
        assertThat(values.split("\",\"")).hasSize(62);
    }

    @Test
    void downloadsOnlyTheHeaderWhenThereIsNothing() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.download(USER, request(List.of(99), List.of(), 0), response);

        assertThat(csv(response.getContentAsByteArray())).hasSize(1);
        verify(repository, never()).run(any());
    }

    private static List<String> csv(byte[] zip) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry = in.getNextEntry();
            assertThat(entry.getName()).isEqualTo("Finance_Report.csv");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(text).endsWith("\n");
            return List.of(text.split("\n"));
        }
    }
}
