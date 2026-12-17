package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.WalletHistoryRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.WalletHistoryRepository;
import com.odeysys.admin.report.repository.WalletHistoryRepository.Organization;
import com.odeysys.admin.report.repository.WalletHistoryRepository.Result;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.admin.report.service.WalletHistoryService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.web.PaginatedResponse;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static com.odeysys.admin.report.StatementSqlTest.cells;
import static com.odeysys.admin.report.StatementSqlTest.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The wallet history around legacy's procedure, which the repository calls as is (and an in-memory database cannot). */
class WalletHistoryServiceTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(7).userType(1).userAlias("root").build();
    private static final LocalDateTime FROM = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime TO = LocalDateTime.of(2026, 1, 31, 0, 0);
    private static final long CREATED = 1765880553000L;

    private final WalletHistoryRepository repository = mock(WalletHistoryRepository.class);
    private final ReportScopeService scopes = mock(ReportScopeService.class);
    private final WalletHistoryService service = new WalletHistoryService(repository, scopes);

    private static final List<WalletHistoryRow> LINES = List.of(
            new WalletHistoryRow(1, null, "AGN11", null, null, "Start Balance", 0.0, 250.0, null),
            new WalletHistoryRow(2, CREATED, "AGN11", "ORD1", "T1", "F_Flight", 150.5, 0.0, "EGP"),
            new WalletHistoryRow(3, null, "AGN11", null, null, "End Balance", 0.0, 99.5, null));

    @BeforeEach
    void organizations() {
        when(scopes.resolve(any(), anyList(), anyList()))
                .thenAnswer(call -> ReportOwners.of(call.getArgument(1), call.getArgument(2)));
        when(repository.findOrganization(11)).thenReturn(Optional.of(new Organization("AGN11", 3, 10)));
        when(repository.findOrganization(10)).thenReturn(Optional.of(new Organization("BRN10", 2, 1)));
        when(repository.findOrganization(99)).thenReturn(Optional.empty());
        when(repository.run(any(), any(), any(), any(), any())).thenReturn(new Result(LINES, 3));
    }

    @Test
    void pagesTheProcedureAndChecksTheAgencyUnderItsBranch() {
        PaginatedResponse<WalletHistoryRow> page = service.search(USER, 11, "2026-01-01", "2026-01-31", 2, 10);

        assertThat(page.payload()).isEqualTo(LINES);
        assertThat(page.total()).isEqualTo(3);
        verify(repository).run("AGN11", FROM, TO, 10, 10);
        verify(scopes).resolve(USER, List.of(10), List.of(11));
    }

    @Test
    void listsEverythingWithoutPageAndSizeAndChecksABranchAsSuch() {
        service.search(USER, 10, "2026-01-01", "2026-01-31", null, 10);
        verify(repository).run("BRN10", FROM, TO, null, null);
        verify(scopes).resolve(USER, List.of(10), List.of());

        service.search(USER, 99, "2026-01-01", "2026-01-31", 0, 5);
        verify(repository).run(isNull(), eq(FROM), eq(TO), eq(5), eq(0));
    }

    @Test
    void answersAnEmptyPageAsLegacy() {
        when(repository.run(any(), any(), any(), anyInt(), anyInt())).thenReturn(new Result(List.of(), 3));
        PaginatedResponse<WalletHistoryRow> page = service.search(USER, 11, "2026-01-01", "2026-01-31", 9, 10);
        assertThat(page.payload()).isNull();
        assertThat(page.total()).isZero();
    }

    @Test
    void refusesADayThatDoesNotParse() {
        assertThatThrownBy(() -> service.search(USER, 11, "01/01/2026", "2026-01-31", 1, 10))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void writesLegacysSheet() throws Exception {
        Sheet sheet = workbook(service.excel(USER, 11, "2026-01-01", "2026-01-31")).getSheet("Wallet History");

        assertThat(sheet.getRow(0).getCell(0)).isNull();
        assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("Wallet History" + LocalDate.now());
        assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("A1:K1");
        assertThat(cells(sheet.getRow(2))).containsExactly("ID", "Creation Time", "Agency ID", "Order ID",
                "Transaction ID", "Type", "Credit Amount", "Debit Amount", "Currency");
        assertThat(cells(sheet.getRow(3))).containsExactly("1.0", "", "AGN11", "", "", "Start Balance", "0.0", "250.0", "");
        assertThat(cells(sheet.getRow(4))).containsExactly("2.0", new Date(CREATED).toString(), "AGN11", "ORD1", "T1",
                "F_Flight", "150.5", "0.0", "EGP");
        assertThat(sheet.getLastRowNum()).isEqualTo(5);
        verify(repository).run("AGN11", FROM, TO, null, null);
    }
}
