package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.SalesPage;
import com.odeysys.admin.report.dto.SalesRequest;
import com.odeysys.admin.report.dto.SalesRow;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.repository.SalesRepository;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.admin.report.service.SalesService;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.List;
import java.util.UUID;

import static com.odeysys.admin.report.StatementSqlTest.cells;
import static com.odeysys.admin.report.StatementSqlTest.workbook;
import static org.assertj.core.api.Assertions.assertThat;

/** The sales report with its SQL, run for real against an in-memory copy of the tables. */
class SalesSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private SalesService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("CREATE TABLE TT_TS_AGENT_ORDER_PRODUCT_REF (ID INT, BOOKING_REF_NO VARCHAR(45), CREATION_TIME DATETIME, ORDER_TYPE INT)",
                "CREATE TABLE TT_TS_AGENT_ORDER (ID INT, ORDER_ID VARCHAR(45), ORDER_TYPE INT, ORDER_CURRENCY VARCHAR(5), AGENCY_ID VARCHAR(45), BRANCH_ID VARCHAR(45))",
                "CREATE TABLE TT_TS_AGENT_ORDER_CUSTOMER (ID INT, FIRST_NAME VARCHAR(45), LAST_NAME VARCHAR(45))",
                """
                        CREATE TABLE TT_TS_FB_INVOICE_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), ODEYSYS_FARE REAL, INVOICE_NUMBER VARCHAR(45),
                            TT_BRANCH_ONFLY_MARKDOWN INT, ODEYSYS_AGENCY_MARKUP REAL, ODEYSYS_AGENT_ONFLY_MARKUP REAL,
                            BRANCH_ONFLY_MARKUP REAL, SEARCH_PCC_ID INT)""",
                """
                        CREATE TABLE TT_TS_FLIGHT_BOOK (FB_BOOKING_REF_NO VARCHAR(45), ORDER_ID VARCHAR(45), CREATED_BY INT,
                            SUPPLIER_NAME VARCHAR(45), BOOKING_TYPE INT, BOOKING_STATUS INT)""",
                "CREATE TABLE TT_TS_TRANSACTION (ID INT, ORDER_ID VARCHAR(45), TRANSACTION_ID VARCHAR(45), CREATION_TIME DATETIME)",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100))",
                "CREATE TABLE TT_TS_SUPPLIER (SUPPLIER_ID INT, SUPPLIER_NAME VARCHAR(45))",
                "CREATE TABLE TT_TS_SUPPLIER_CREDENTIAL (CREDENTIAL_ID INT, SUPPLIER_ID INT)",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)")
                .forEach(sql -> jdbc.sql(sql).update());
        org("BRN10", 10, "Cairo", null, 2);
        org("BRN20", 20, "Giza", null, 2);
        org("AGN11", 11, "Nile", 10, 3);
        org("AGN21", 21, "Pyramid", 20, 3);
        jdbc.sql("INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)").update();
        jdbc.sql("INSERT INTO TT_USER VALUES (50, 'Sara')").update();
        jdbc.sql("INSERT INTO TT_TS_SUPPLIER VALUES (1, 'Amadeus'), (2, 'Sabre')").update();
        jdbc.sql("INSERT INTO TT_TS_SUPPLIER_CREDENTIAL VALUES (7, 2)").update();

        sale(1, "AGN11", "BRN10", "2026-01-10 11:00:00", 2, 2, 0, 100f, 1, "INV1");
        sale(2, "AGN11", "BRN10", "2026-01-12 11:00:00", 1, 2, 0, 200.5f, 0, null);
        sale(3, "AGN21", "BRN20", "2026-01-11 11:00:00", 2, 5, 0, 50f, 0, "INV3");
        sale(4, "null", "BRN10", "2026-01-09 11:00:00", 2, 9, 0, 30f, 0, "INV4");
        sale(5, "AGN11", "BRN10", "2026-01-13 11:00:00", 2, 1, 0, 40f, 0, "INV5");
        sale(6, "AGN11", "BRN10", "2026-01-14 11:00:00", 2, 2, 1, 40f, 0, "INV6");
        service = new SalesService(new SalesRepository(jdbc), new ReportScopeService(new ReportScopeRepository(jdbc)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void org(String id, int group, String name, Integer parent, int type) {
        jdbc.sql("INSERT INTO TT_ORGANIZATION VALUES (?, ?, ?, 1, 1)").params(id, group, type).update();
        jdbc.sql("INSERT INTO TT_USER_GROUP VALUES (?, ?, ?)").params(group, name, parent).update();
    }

    /** Booking type 2 names the supplier (Amadeus); any other finds it through search PCC 7 (Sabre). */
    private void sale(int id, String agency, String branch, String time, int bookingType, int status, int orderType,
                      float fare, int markdown, String invoice) {
        String ref = "FB" + id;
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF VALUES (?, ?, ?, ?)").params(id, ref, time, orderType).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER VALUES (?, ?, 0, 'EGP', ?, ?)").params(id, "ORD" + id, agency, branch).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_CUSTOMER VALUES (?, 'Adam', ?)").params(id, "Doe" + id).update();
        jdbc.sql("INSERT INTO TT_TS_FB_INVOICE_DETAIL VALUES (?, ?, ?, ?, 10, 5, 3, 7)").params(ref, fare, invoice, markdown).update();
        jdbc.sql("INSERT INTO TT_TS_FLIGHT_BOOK VALUES (?, ?, 50, 'Amadeus', ?, ?)").params(ref, "ORD" + id, bookingType, status).update();
        jdbc.sql("INSERT INTO TT_TS_TRANSACTION VALUES (?, ?, ?, ?)").params(id, "ORD" + id, "T" + id, time).update();
    }

    private static SalesRequest january(List<Integer> branches, List<Integer> agencies) {
        return new SalesRequest(branches, agencies, "2026-01-01", "2026-01-31", null, null, null, null);
    }

    private static List<String> transactions(SalesPage page) {
        return page.payload().stream().map(SalesRow::txnId).toList();
    }

    @Test
    void salesOfTheAgenciesNewestFirstWithTheirTotal() {
        SalesPage page = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), null, null);
        // T4: the branch's own; T5: not a sale; T6: not a flight
        assertThat(transactions(page)).containsExactly("T2", "T3", "T1");
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.totalAmount()).isEqualTo(118.0 + 215.5 + 65.0);
        assertThat(page.payload().get(2)).isEqualTo(new SalesRow("Cairo", "Nile", "Adam Doe1", "10-01-2026", "T1", "INV1",
                "Amadeus", "Sara", 100.0, 18.0, 118.0));
        assertThat(page.payload().getFirst()).isEqualTo(new SalesRow("Cairo", "Nile", "Adam Doe2", "12-01-2026", "T2", "",
                "Sabre", "Sara", 200.5, 15.0, 215.5));
    }

    @Test
    void pagesInMemoryAndFilters() {
        SalesPage second = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), 2, 2);
        assertThat(transactions(second)).containsExactly("T1");
        assertThat(second.total()).isEqualTo(3);
        assertThat(second.totalAmount()).isEqualTo(398.5);
        assertThat(service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), 3, 2).payload()).isEmpty();
        SalesPage own = service.search(SUPER_ADMIN, january(List.of(10), List.of()), 1, 10);
        assertThat(transactions(own)).containsExactly("T4");
        assertThat(own.payload().getFirst().agencyName()).isNull();
        SalesPage none = service.search(SUPER_ADMIN, january(List.of(20), List.of()), 1, 10);
        assertThat(none.total()).isZero();
        assertThat(none.totalAmount()).isEqualTo(0.0);
        assertThat(transactions(service.search(BRANCH_ADMIN, january(List.of(10, 20), List.of(ALL)), 1, 10)))
                .containsExactly("T2", "T1");
        assertThat(transactions(service.search(SUPER_ADMIN, new SalesRequest(List.of(10, 20), List.of(ALL), "2026-01-01",
                "2026-01-31", "2026-01-11", null, null, null), 1, 10))).containsExactly("T3");
        assertThat(transactions(service.search(SUPER_ADMIN, new SalesRequest(List.of(10, 20), List.of(ALL), "2026-01-01",
                "2026-01-31", null, "INV1", null, null), 1, 10))).containsExactly("T1");
        assertThat(transactions(service.search(SUPER_ADMIN, new SalesRequest(List.of(10, 20), List.of(ALL), "2026-01-01",
                "2026-01-31", null, null, "Adam Doe2", null), 1, 10))).containsExactly("T2");
        assertThat(transactions(service.search(SUPER_ADMIN, new SalesRequest(List.of(10, 20), List.of(ALL), "2026-01-01",
                "2026-01-31", null, null, null, "T3"), 1, 10))).containsExactly("T3");
    }

    @Test
    void writesTheLegacySpreadsheet() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)))).getSheet("Sales Report");
        assertThat(cells(sheet.getRow(0)).getFirst()).isEqualTo(" Sales Report ");
        assertThat(cells(sheet.getRow(2))).containsExactly("Sr.NO.", "Customer Name", "Date of Txn", "TXN Number", "Supplier",
                "Invoice Number", "Agency Name", "Branch Name", "Agent Name", "Payable To NDC ", "Total Markup",
                "Sales Amount", "Currency");
        assertThat(cells(sheet.getRow(3))).containsExactly("1.0", "Adam Doe2", "2026-01-12 ", "T2", "Sabre", "", "Nile",
                "Cairo", "Sara", "200.500", "15.000", "215.500", "EGP");
        assertThat(cells(sheet.getRow(6))).containsExactly("", "", "", "", "", "", "", "", "", "", "TotalAmount",
                "398.500", "");

        Sheet empty = workbook(service.excel(SUPER_ADMIN, january(List.of(20), List.of()))).getSheet("Sales Report");
        assertThat(cells(empty.getRow(3)).get(11)).isEqualTo("0.000");
    }
}
