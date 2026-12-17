package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.AgencyWalletRequest;
import com.odeysys.admin.report.dto.AgencyWalletRow;
import com.odeysys.admin.report.repository.AgencyWalletRepository;
import com.odeysys.admin.report.repository.AgencyWalletRepository.Wallet;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.AgencyWalletService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.web.PaginatedResponse;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static com.odeysys.admin.report.StatementSqlTest.cells;
import static com.odeysys.admin.report.StatementSqlTest.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The agency wallet report around legacy's procedure, which the repository calls as is (and an in-memory database cannot). */
class AgencyWalletServiceTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(7).userType(1).userAlias("root").build();
    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 1, 10, 10, 22, 33);

    private final AgencyWalletRepository repository = mock(AgencyWalletRepository.class);
    private final ReportScopeService scopes = mock(ReportScopeService.class);
    private final ReportScopeRepository scopeRepository = mock(ReportScopeRepository.class);
    private final AgencyWalletService service = new AgencyWalletService(repository, scopes, scopeRepository);

    /** In EGP (1): same currency. */
    private static Wallet own() {
        return new Wallet("AGN11", "Nile", "Cairo", new BigDecimal("1000.00"), 30, new BigDecimal("250.5"),
                new BigDecimal("100"), 12, 10, FIRST, null, false, 1, "EGP", 1.0, new BigDecimal("5"), "Egypt", "Cairo",
                "Nasr City", new BigDecimal("-145.5"));
    }

    /** In USD (2) with a rate of 4 to EGP. */
    private static Wallet converted() {
        return new Wallet("AGN12", "Sea", "Alex", new BigDecimal("400"), 10, new BigDecimal("400"), null, -3, 30, null,
                null, true, 2, "USD", 4.0, BigDecimal.ZERO, "Egypt", null, null, new BigDecimal("-400"));
    }

    /** In AED (3) without a rate: amounts stay in AED. */
    private static Wallet noRate() {
        return new Wallet("BRN30", "Alex branch", "Root", null, null, new BigDecimal("10"), new BigDecimal("20"), 4, 1,
                null, FIRST, null, 3, "AED", -1.0, BigDecimal.ZERO, null, null, null, new BigDecimal("10"));
    }

    @BeforeEach
    void scope() {
        when(scopes.resolve(any(), anyList(), anyList()))
                .thenAnswer(call -> ReportOwners.of(call.getArgument(1), call.getArgument(2)));
        when(scopeRepository.findOrganizationCodes(List.of(10), 2)).thenReturn(List.of("BRN10"));
        when(scopeRepository.findOrganizationCodes(List.of(11, 12), 3)).thenReturn(List.of("AGN11", "AGN12"));
        when(repository.findCurrencyCode(1)).thenReturn(Optional.of("EGP"));
        when(repository.run(anyString(), any(), anyInt(), anyBoolean())).thenReturn(List.of(own(), converted(), noRate()));
    }

    @Test
    void convertsIntoTheChosenCurrencyAsLegacy() {
        PaginatedResponse<AgencyWalletRow> page = service.search(USER,
                new AgencyWalletRequest(List.of(10), List.of(11, 12), 1, true), null, null);

        verify(repository).run("BRN10", "AGN11,AGN12", 1, true);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload()).containsExactly(
                new AgencyWalletRow(1, "Cairo", "Nile", "EGP", 1.0, "AGN11", false, new BigDecimal("1000.000"),
                        new BigDecimal("250.500"), 12, 30, new BigDecimal("100.000"), new BigDecimal("5.000"),
                        new BigDecimal("-145.500"), "2026-01-10 10:22:33.0", null, "Egypt", "Cairo", "Nasr City"),
                new AgencyWalletRow(2, "Alex", "Sea", "EGP", 4.0, "AGN12", true, new BigDecimal("100.000"),
                        new BigDecimal("100.000"), 10, 10, new BigDecimal("0.000"), new BigDecimal("0.000"),
                        new BigDecimal("-100.000"), null, null, "Egypt", null, null),
                new AgencyWalletRow(3, "Alex branch", "Alex branch", "AED", -1.0, "BRN30", null, new BigDecimal("0.000"),
                        new BigDecimal("10.000"), 0, 0, new BigDecimal("20.000"), new BigDecimal("0.000"),
                        new BigDecimal("10.000"), null, "2026-01-10 10:22:33.0", null, null, null));
    }

    @Test
    void pagesInMemoryAndAsksForAllAgenciesOrTheBranches() {
        PaginatedResponse<AgencyWalletRow> page = service.search(USER,
                new AgencyWalletRequest(List.of(10), List.of(-11), 1, false), 2, 2);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload()).extracting(AgencyWalletRow::id, AgencyWalletRow::organizationCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "BRN30"));
        verify(repository).run("BRN10", "ALL", 1, false);

        service.search(USER, new AgencyWalletRequest(List.of(10), null, 1, false), 0, 10);
        verify(repository).run("BRN10", null, 1, false);
    }

    @Test
    void reportsNothingWithoutAnOrganizationCode() {
        assertThat(service.search(USER, new AgencyWalletRequest(List.of(99), List.of(), 1, false), 1, 10).payload())
                .isEmpty();
        assertThat(service.search(USER, new AgencyWalletRequest(List.of(10), List.of(98), 1, false), 1, 10).total())
                .isZero();
        verify(repository, never()).run(anyString(), any(), anyInt(), anyBoolean());
    }

    @Test
    void writesLegacysSheet() throws Exception {
        HSSFWorkbook book = workbook(service.excel(USER, new AgencyWalletRequest(List.of(10), List.of(11, 12), 1, false)));
        Sheet sheet = book.getSheet("Wallet Report");

        assertThat(cells(sheet.getRow(0))).containsExactly("Wallet Report ", "", "");
        assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("A1:N1");
        assertThat(cells(sheet.getRow(2))).hasSize(19).startsWith("Sr.NO.", "Branch Name ", "Agency Name")
                .endsWith("City Name", "Net Amount");
        assertThat(cells(sheet.getRow(3))).startsWith("1.0", "Cairo", "Nile", "EGP", "1.0", "AGN11", "1000.0", "30.0",
                "250.5", "100.0", "12.0");
        assertThat(sheet.getRow(3).getCell(11).getLocalDateTimeCellValue()).isEqualTo(FIRST);
        assertThat(sheet.getRow(3).getCell(11).getCellStyle().getDataFormatString()).isEqualTo("d/m/yy h:mm");
        assertThat(sheet.getRow(3).getCell(12).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.BLANK);
        assertThat(cells(sheet.getRow(3)).subList(13, 19)).containsExactly("NO", "5.0", "Egypt", "Cairo", "Nasr City",
                "-145.5");
        assertThat(sheet.getRow(5).getCell(4).getStringCellValue()).startsWith("No available rate of exchange");
        assertThat(cells(sheet.getRow(6))).hasSize(19).containsOnly("");
        assertThat(sheet.getLastRowNum()).isEqualTo(6);
    }

    @Test
    void writesTheHeaderWhenThereIsNothing() throws Exception {
        Sheet sheet = workbook(service.excel(USER, new AgencyWalletRequest(List.of(99), null, 1, false)))
                .getSheet("Wallet Report");
        assertThat(sheet.getLastRowNum()).isEqualTo(3);
    }
}
