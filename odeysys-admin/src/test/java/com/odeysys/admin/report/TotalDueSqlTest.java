package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.TotalDueRequest;
import com.odeysys.admin.report.dto.TotalDueRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.admin.report.repository.TotalDueRepository;
import com.odeysys.admin.report.service.TotalDueService;
import com.odeysys.common.web.PaginatedResponse;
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

/** The total due report with its SQL, run for real against an in-memory copy of the tables. */
class TotalDueSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    /** Assigned to branch 10 only. */
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private TotalDueService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("CREATE TABLE TT_TS_AGENT_ORDER_PRODUCT_REF (ID INT, BOOKING_REF_NO VARCHAR(45), CREATION_TIME DATETIME, ORDER_TYPE INT)",
                "CREATE TABLE TT_TS_FB_INVOICE_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), ODEYSYS_FARE FLOAT, INVOICE_NUMBER VARCHAR(45))",
                "CREATE TABLE TT_TS_AGENT_ORDER_CUSTOMER (ID INT, FIRST_NAME VARCHAR(45), LAST_NAME VARCHAR(45), CUSTOMER_TYPE INT)",
                "CREATE TABLE TT_TS_FB_SEGMENT_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), SP_PNR VARCHAR(45))",
                "CREATE TABLE TT_TS_AGENT_ORDER (ID INT, ORDER_ID VARCHAR(45), AGENCY_ID VARCHAR(45), BRANCH_ID VARCHAR(45), ORDER_CURRENCY VARCHAR(5))",
                "CREATE TABLE TT_TS_FLIGHT_BOOK (ORDER_ID VARCHAR(45), BOOKING_STATUS INT)",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)")
                .forEach(sql -> jdbc.sql(sql).update());
        org("BRN10", 10, "Cairo", null, 2, 1);
        org("BRN20", 20, "Giza", null, 2, 1);
        org("AGN11", 11, "Nile", 10, 3, 1);
        org("AGN12", 12, "Delta", 10, 3, 0);
        org("AGN21", 21, "Pyramid", 20, 3, 1);
        jdbc.sql("INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)").update();

        booking(1, "FB1", "AGN11", "BRN10", "2026-01-10 09:30:00", 100.1236f, 2, 0, "INV1", "Adam", 2);
        booking(2, "FB2", "AGN12", "BRN10", "2026-01-11 10:00:00", 50f, 5, 0, null, "Bob", 1);
        booking(3, "FB3", "AGN21", "BRN20", "2026-01-12 11:00:00", 70f, 2, 0, "INV3", "Carl", 1);
        booking(4, "FB4", "null", "BRN10", "2026-01-13 12:00:00", 20.5f, 9, 0, "INV4", "Dina", 1);
        booking(5, "FB5", "AGN11", "BRN10", "2026-01-14 12:00:00", 30f, 1, 0, "INV5", "Eve", 1);
        booking(6, "FB6", "AGN11", "BRN10", "2026-01-15 12:00:00", 40f, 2, 1, "INV6", "Fay", 1);
        booking(7, "FB7", "AGN11", "BRN10", "2026-02-01 00:00:01", 40f, 2, 0, "INV7", "Gus", 1);
        service = new TotalDueService(new TotalDueRepository(jdbc), new ReportScopeService(new ReportScopeRepository(jdbc)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void org(String id, int group, String name, Integer parent, int type, int status) {
        jdbc.sql("INSERT INTO TT_ORGANIZATION VALUES (?, ?, ?, 1, ?)").params(id, group, type, status).update();
        jdbc.sql("INSERT INTO TT_USER_GROUP VALUES (?, ?, ?)").params(group, name, parent).update();
    }

    private void booking(int id, String ref, String agency, String branch, String time, float amount, int status,
                         int customerType, String invoice, String name, int segments) {
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF VALUES (?, ?, ?, 0)").params(id, ref, time).update();
        jdbc.sql("INSERT INTO TT_TS_FB_INVOICE_DETAIL VALUES (?, ?, ?)").params(ref, amount, invoice).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_CUSTOMER VALUES (?, ?, 'Doe', ?)").params(id, name, customerType).update();
        for (int i = 0; i < segments; i++) {
            jdbc.sql("INSERT INTO TT_TS_FB_SEGMENT_DETAIL VALUES (?, NULL)").param(ref).update();
        }
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER VALUES (?, ?, ?, ?, 'EGP')").params(id, "ORD" + id, agency, branch).update();
        jdbc.sql("INSERT INTO TT_TS_FLIGHT_BOOK VALUES (?, ?)").params("ORD" + id, status).update();
    }

    private static TotalDueRequest january(List<Integer> branches, List<Integer> agencies) {
        return new TotalDueRequest(branches, agencies, "2026-01-01", "2026-01-31", null, null, null);
    }

    private static List<String> refs(PaginatedResponse<TotalDueRow> page) {
        return page.payload().stream().map(TotalDueRow::bookingReference).toList();
    }

    @Test
    void allAgenciesOfTheBranchesInTheDueStatusesNewestFirst() {
        PaginatedResponse<TotalDueRow> page = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), null, null);
        // FB2: inactive agency; FB4: the branch's own; FB5: not due; FB6: not retail; FB7: February
        assertThat(refs(page)).containsExactly("FB3", "FB1");
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.payload().get(1)).isEqualTo(new TotalDueRow("Cairo", "Nile", "10-01-2026", "INV1", "Adam Doe",
                "FB1", 100.124, "EGP", "Flight", "Retail"));
    }

    @Test
    void chosenAgenciesOrTheBranchesOwnBookings() {
        assertThat(refs(service.search(SUPER_ADMIN, january(List.of(10), List.of(12, 21)), null, null)))
                .containsExactly("FB3", "FB2");
        TotalDueRow own = service.search(SUPER_ADMIN, january(List.of(10), List.of()), null, null).payload().getFirst();
        assertThat(own).isEqualTo(new TotalDueRow("Cairo", null, "13-01-2026", "INV4", "Dina Doe", "FB4", 20.5, "EGP",
                "Flight", "Retail"));
        assertThat(service.search(SUPER_ADMIN, january(null, List.of()), null, null).total()).isZero();
        assertThat(service.search(SUPER_ADMIN, january(List.of(), List.of(ALL)), null, null).total()).isZero();
        assertThat(service.search(SUPER_ADMIN, january(List.of(10), List.of(12)), null, null).payload().getFirst().invoiceNumber())
                .isEmpty();
    }

    @Test
    void aBranchAdminSeesOnlyTheirBranches() {
        assertThat(refs(service.search(BRANCH_ADMIN, january(List.of(10, 20), List.of(ALL)), null, null))).containsExactly("FB1");
        assertThat(refs(service.search(BRANCH_ADMIN, january(List.of(10), List.of(11, 21)), null, null))).containsExactly("FB1");
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, january(List.of(20), List.of()), null, null))
                .isInstanceOf(ForbiddenException.class).hasMessage(ReportScopeService.NOT_AUTHORIZED);
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, january(List.of(10), List.of(21)), null, null))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, january(List.of(), List.of(ALL)), null, null))
                .isInstanceOf(ForbiddenException.class);
        AdminSessionUser agencyUser = AdminSessionUser.builder().userId(6).userType(3).userAlias("agent").build();
        assertThatThrownBy(() -> service.search(agencyUser, january(List.of(10), List.of()), null, null))
                .isInstanceOf(ForbiddenException.class);
        assertThat(refs(service.search(BRANCH_ADMIN, january(List.of(ALL), List.of(ALL)), null, null))).containsExactly("FB1");
        assertThat(refs(service.search(BRANCH_ADMIN, january(List.of(10), List.of()), null, null))).containsExactly("FB4");
    }

    @Test
    void filtersAndPages() {
        TotalDueRequest all = january(List.of(10, 20), List.of(11, 12, 21));
        PaginatedResponse<TotalDueRow> second = service.search(SUPER_ADMIN, all, 2, 2);
        assertThat(refs(second)).containsExactly("FB1");
        assertThat(second.total()).isEqualTo(3);
        assertThat(service.search(SUPER_ADMIN, all, 0, 2).payload()).hasSize(3);
        assertThat(refs(service.search(SUPER_ADMIN, new TotalDueRequest(List.of(10, 20), List.of(11, 12, 21), "2026-01-01",
                "2026-01-31", "INV3", null, null), null, null))).containsExactly("FB3");
        assertThat(refs(service.search(SUPER_ADMIN, new TotalDueRequest(List.of(10, 20), List.of(11, 12, 21), "2026-01-01",
                "2026-01-31", null, "Bob D", null), null, null))).containsExactly("FB2");
        assertThat(refs(service.search(SUPER_ADMIN, new TotalDueRequest(List.of(10, 20), List.of(11, 12, 21), "2026-01-01",
                "2026-01-31", null, "%", null), null, null))).isEmpty();
        assertThat(refs(service.search(SUPER_ADMIN, new TotalDueRequest(List.of(10, 20), List.of(11, 12, 21), "2026-01-01",
                "2026-01-31", null, null, "FB2"), null, null))).containsExactly("FB2");
    }

    @Test
    void writesTheLegacySpreadsheet() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)))).getSheet("Total Due Report");
        assertThat(cells(sheet.getRow(0))).containsExactly(" Total Due Report ", "", "");
        assertThat(cells(sheet.getRow(2))).containsExactly("Sr.NO.", "Invoice Date", "Invoice Number", "Customer Name",
                "Booking RefNo", "Amount Payable To NDC ", "Currency ", "Branch Name", "Agency Name");
        assertThat(cells(sheet.getRow(3))).containsExactly("1.0", "2026-01-12 11:00:00", "INV3", "Carl Doe", "FB3", "70.000",
                "EGP", "Giza", "Pyramid");
        assertThat(cells(sheet.getRow(5))).containsExactly("", "", "", "", "TotalAmount", "170.124", "", "", "");

        Sheet empty = workbook(service.excel(SUPER_ADMIN, january(List.of(), List.of()))).getSheet("Total Due Report");
        assertThat(cells(empty.getRow(3))).containsExactly("", "", "", "", "TotalAmount", "0.000", "", "", "");
    }

    private static HSSFWorkbook workbook(com.odeysys.common.excel.LegacyXls xls) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        xls.writeTo(response, "x.xls");
        return new HSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    private static List<String> cells(Row row) {
        List<String> values = new ArrayList<>();
        row.forEach(cell -> values.add(switch (cell.getCellType()) {
            case NUMERIC -> String.valueOf(cell.getNumericCellValue());
            default -> cell.getStringCellValue();
        }));
        return values;
    }
}
