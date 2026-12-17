package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.StatementPage;
import com.odeysys.admin.report.dto.StatementRequest;
import com.odeysys.admin.report.dto.StatementRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.repository.StatementRepository;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.admin.report.service.StatementService;
import com.odeysys.common.excel.LegacyXls;
import com.odeysys.common.error.exception.ForbiddenException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The statement report with its SQL, run for real against an in-memory copy of the tables. */
class StatementSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    /** Assigned to branch 10 only. */
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private StatementService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE NEW_STMT_REPORT (agencyName VARCHAR(100), branchName VARCHAR(100), OrgID VARCHAR(50),
                            creationTime DATETIME, productName VARCHAR(20), transactionId VARCHAR(20), amount REAL, transtype INT,
                            WalletBalance REAL, Status VARCHAR(50), PnrNumber VARCHAR(50), TicketNumber VARCHAR(50),
                            Route VARCHAR(500), PaxNo VARCHAR(100), PaxName VARCHAR(500), TotalPayable VARCHAR(100),
                            Discount VARCHAR(100), AirlineCode VARCHAR(50))""",
                "CREATE TABLE TT_TS_TRANSACTION (TRANSACTION_ID VARCHAR(45), ORDER_ID VARCHAR(45), USER_ID INT)",
                "CREATE TABLE TT_TS_FLIGHT_BOOK (ID INT, ORDER_ID VARCHAR(45), LOGIN_ID INT)",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100))",
                "CREATE TABLE REPORT_TIME (report_name VARCHAR(50), last_mod_time DATETIME)",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)")
                .forEach(sql -> jdbc.sql(sql).update());
        org("BRN10", 10, "Cairo", null, 2);
        org("BRN20", 20, "Giza", null, 2);
        org("AGN11", 11, "Nile", 10, 3);
        org("AGN21", 21, "Pyramid", 20, 3);
        jdbc.sql("INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)").update();
        jdbc.sql("INSERT INTO TT_USER VALUES (50, 'Sara'), (51, 'Omar')").update();
        jdbc.sql("INSERT INTO REPORT_TIME VALUES ('NEW_STMT_REPORT', '2026-01-20 05:00:00')").update();

        line("Nile", "Cairo", "AGN11", "2026-01-10 10:00:00", "TR1", 100.125f, 0, 900.5f, "Booked", "100.125", "2.5");
        line("Nile", "Cairo", "AGN11", "2026-01-10 10:00:01", "TR1", 100.125f, 0, 900.5f, "Booked", "100.125", "2.5");
        line("Nile", "Cairo", "AGN11", "2026-01-11 09:00:00", "TR1", 100f, 1, 1000.5f, "Cancelled", null, null);
        line("Nile", "Cairo", "AGN11", "2026-01-12 09:00:00", "TR2", 50f, 1, null, null, null, "");
        line("Pyramid", "Giza", "AGN21", "2026-01-12 12:00:00", "TR3", 70f, 0, 10f, "Booked", "70", null);
        line(null, "Cairo", "BRN10", "2026-01-13 12:00:00", "TR4", 20f, 0, 5f, "Booked", "20", null);
        line("Nile", "Cairo", "AGN11", "2026-02-01 00:00:00", "TR5", 1f, 0, 1f, "Booked", "1", null);
        jdbc.sql("INSERT INTO TT_TS_TRANSACTION VALUES ('TR1', 'ORD1', 51), ('TR2', 'ORD2', 51), ('TR3', 'ORD3', NULL),"
                + " ('TR4', 'ORD4', 51), ('TR5', 'ORD5', 51)").update();
        jdbc.sql("INSERT INTO TT_TS_FLIGHT_BOOK VALUES (1, 'ORD1', 51), (2, 'ORD1', 50)").update();
        service = new StatementService(new StatementRepository(jdbc), new ReportScopeService(new ReportScopeRepository(jdbc)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void org(String id, int group, String name, Integer parent, int type) {
        jdbc.sql("INSERT INTO TT_ORGANIZATION VALUES (?, ?, ?, 1, 1)").params(id, group, type).update();
        jdbc.sql("INSERT INTO TT_USER_GROUP VALUES (?, ?, ?)").params(group, name, parent).update();
    }

    private void line(String agency, String branch, String org, String time, String transaction, float amount, int type,
                      Float wallet, String status, String totalPayable, String discount) {
        jdbc.sql("INSERT INTO NEW_STMT_REPORT VALUES (?, ?, ?, ?, 'Flight', ?, ?, ?, ?, ?, 'PNR', 'TK', 'CAI-DXB', '1', 'Adam', ?, ?, 'MS')")
                .params(agency, branch, org, time, transaction, amount, type, wallet, status, totalPayable, discount).update();
    }

    private static StatementRequest january(List<Integer> branches, List<Integer> agencies) {
        return new StatementRequest(branches, agencies, "2026-01-01", "2026-01-31");
    }

    private static List<String> transactions(StatementPage page) {
        return page.payload().stream().map(StatementRow::transactionId).toList();
    }

    @Test
    void listsTheStatementInIssueOrder() {
        StatementPage page = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), 1, 10);
        assertThat(transactions(page)).containsExactly("TR1", "TR1", "TR1", "TR2", "TR3");
        assertThat(page.total()).isEqualTo(5);
        assertThat(page.lastModTime()).isEqualTo("2026-01-20 05:00:00.0");
        assertThat(page.payload().getFirst()).isEqualTo(new StatementRow("Cairo", "Nile", "AGN11", "Flight", "Adam",
                "10-1-2026 10:00:00", "PNR", "TK", "Booked", "TR1", "Sara", "CAI-DXB", 100.125, 2.5, 100.125, null, 900.5, "MS"));
        assertThat(page.payload().get(3)).isEqualTo(new StatementRow("Cairo", "Nile", "AGN11", "Flight", "Adam",
                "12-1-2026 09:00:00", "PNR", "TK", null, "TR2", "Omar", "CAI-DXB", 0.0, 0.0, 0.0, 50.0, 0.0, "MS"));
        assertThat(page.payload().get(4).initiatedBy()).isNull();
    }

    @Test
    void pagesAndOwners() {
        StatementPage second = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), 2, 2);
        assertThat(transactions(second)).containsExactly("TR1", "TR2");
        assertThat(second.total()).isEqualTo(5);
        assertThat(service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), null, null).payload()).hasSize(5);
        assertThat(transactions(service.search(SUPER_ADMIN, january(List.of(10), List.of()), 1, 10))).containsExactly("TR4");
        assertThat(transactions(service.search(SUPER_ADMIN, january(List.of(20), List.of(21)), 1, 10))).containsExactly("TR3");
        assertThat(transactions(service.search(BRANCH_ADMIN, january(List.of(10, 20), List.of(ALL)), 1, 10)))
                .containsExactly("TR1", "TR1", "TR1", "TR2");
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, january(List.of(20), List.of(ALL)), 1, 10))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void nothingBeforeTheStatementTableExisted() {
        StatementPage page = service.search(SUPER_ADMIN, new StatementRequest(List.of(10), List.of(ALL), "2021-06-01", "2026-01-31"), 1, 10);
        assertThat(page.payload()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.lastModTime()).isEqualTo("2026-01-20 05:00:00.0");
    }

    @Test
    void theSpreadsheetShowsAnAmountOncePerTransactionAndStatus() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)))).getSheet("Statement Report");
        assertThat(cells(sheet.getRow(2)).subList(0, 4)).containsExactly("Sr.No.", "Branch Name", "Agency Name", "Organization Code");
        // Sr, status, transaction, initiated by, total payable, discount, debit, credit, wallet
        assertThat(summary(sheet.getRow(3))).containsExactly("1", "Booked", "TR1", "Sara", "100.125", "2.5", "100.12", "0.0", "900.5");
        assertThat(summary(sheet.getRow(4))).containsExactly("2", "Booked", "TR1", "Sara", "100.125", "2.5", "0.0", "0.0", "0.0");
        assertThat(summary(sheet.getRow(5))).containsExactly("3", "Cancelled", "TR1", "Sara", "", "0.0", "0.0", "100.0", "1000.5");
        assertThat(summary(sheet.getRow(6))).containsExactly("4", "", "TR2", "Omar", "", "0.0", "0.0", "50.0", "0.0");
        assertThat(summary(sheet.getRow(7))).containsExactly("5", "Booked", "TR3", "", "70", "0.0", "70.0", "0.0", "10.0");
        assertThat(cells(sheet.getRow(3)).subList(1, 7)).containsExactly("Cairo", "Nile", "AGN11", "Flight", "2026-01-10 10:00:00", "Adam");
        assertThat(sheet.getRow(8)).isNull();

        Sheet empty = workbook(service.excel(SUPER_ADMIN, january(List.of(10), List.of(11)))).getSheet("Statement Report");
        assertThat(cells(empty.getRow(2)).getFirst()).isEqualTo("Sr.No.");
        Sheet none = workbook(service.excel(SUPER_ADMIN, january(List.of(20), List.of()))).getSheet("Statement Report");
        assertThat(none.getRow(2)).isNull();
    }

    private static List<String> summary(Row row) {
        List<String> all = cells(row);
        return List.of(all.get(0), all.get(9), all.get(10), all.get(11), all.get(13), all.get(14), all.get(15), all.get(16),
                all.get(17));
    }

    static HSSFWorkbook workbook(LegacyXls xls) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        xls.writeTo(response, "x.xls");
        return new HSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    static List<String> cells(Row row) {
        List<String> values = new ArrayList<>();
        row.forEach(cell -> values.add(switch (cell.getCellType()) {
            case NUMERIC -> String.valueOf(cell.getNumericCellValue());
            default -> cell.getStringCellValue();
        }));
        return values;
    }
}
