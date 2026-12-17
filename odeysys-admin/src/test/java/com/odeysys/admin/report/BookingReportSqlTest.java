package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.BookingReportRequest;
import com.odeysys.admin.report.dto.BookingReportRow;
import com.odeysys.admin.report.repository.BookingReportRepository;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.BookingReportService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.web.PaginatedResponse;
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

/** The booking report with its SQL, run for real against an in-memory copy of the tables. */
class BookingReportSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private BookingReportService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_FLIGHT_BOOK (FB_BOOKING_REF_NO VARCHAR(45), ORDER_ID VARCHAR(45), CREATED_BY INT,
                            CREATION_TIME DATETIME, NO_OF_PASSENGER INT, BOOKING_STATUS INT)""",
                "CREATE TABLE TT_TS_FB_INVOICE_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), INVOICE_NUMBER VARCHAR(45))",
                "CREATE TABLE TT_TS_FB_SEGMENT_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), SEGMENT_NO INT, TRAVEL_DATE DATETIME, AIRLINE_PNR VARCHAR(20))",
                "CREATE TABLE TT_TS_AGENT_ORDER (ID INT, ORDER_ID VARCHAR(45), AGENCY_ID VARCHAR(45), BRANCH_ID VARCHAR(45))",
                """
                        CREATE TABLE TT_TS_AGENT_ORDER_CUSTOMER (ID INT, FIRST_NAME VARCHAR(45), LAST_NAME VARCHAR(45),
                            CUSTOMER_TYPE INT, EMAIL_ID VARCHAR(100), MOBILE_NO VARCHAR(20))""",
                "CREATE TABLE TT_TS_AGENT_ORDER_PRODUCT_REF (ID INT, ORDER_TYPE INT)",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100))",
                "CREATE TABLE TT_TS_FB_PASSENGER_DETAIL (FB_BOOKING_REF_NO VARCHAR(45))",
                "CREATE TABLE TT_TS_FB_PAX_SEG_BOOK_DETAIL (FB_BOOKING_REF_NO VARCHAR(45), TICKET_NO VARCHAR(45))",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(45), INT_CODE INT, VALUE VARCHAR(45))",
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
        jdbc.sql("INSERT INTO TT_ENUM_VALUES VALUES ('BOOKING_STATUS', 1, 'Booked'), ('BOOKING_STATUS', 2, 'Cancelled')").update();

        booking(1, "AGN11", "BRN10", "2026-01-10 10:00:00", 1, 0, 0, "INV1");
        jdbc.sql("INSERT INTO TT_TS_FB_SEGMENT_DETAIL VALUES ('FB1', 1, '2026-02-01 08:30:00', 'PNR1'), ('FB1', 2, '2026-02-05 09:00:00', 'PNR1')").update();
        jdbc.sql("INSERT INTO TT_TS_FB_PASSENGER_DETAIL VALUES ('FB1')").update(); // two passengers
        booking(2, "AGN11", "BRN10", "2026-01-12 11:00:00", 2, 0, 0, null);
        booking(3, "AGN21", "BRN20", "2026-01-11 11:00:00", 1, 0, 0, "INV3");
        booking(4, "null", "BRN10", "2026-01-09 11:00:00", 1, 0, 0, "INV4");
        booking(5, "AGN11", "BRN10", "2026-01-13 11:00:00", 1, 1, 0, "INV5"); // not a retail client
        booking(6, "AGN11", "BRN10", "2026-01-14 11:00:00", 1, 0, 1, "INV6"); // not a flight
        booking(7, "AGN11", "BRN10", "2026-02-02 11:00:00", 1, 0, 0, "INV7"); // after the dates
        service = new BookingReportService(new BookingReportRepository(jdbc),
                new ReportScopeService(new ReportScopeRepository(jdbc)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void org(String id, int group, String name, Integer parent, int type) {
        jdbc.sql("INSERT INTO TT_ORGANIZATION VALUES (?, ?, ?, 1, 1)").params(id, group, type).update();
        jdbc.sql("INSERT INTO TT_USER_GROUP VALUES (?, ?, ?)").params(group, name, parent).update();
    }

    private void booking(int id, String agency, String branch, String time, int status, int customerType, int orderType,
                         String invoice) {
        String ref = "FB" + id;
        jdbc.sql("INSERT INTO TT_TS_FLIGHT_BOOK VALUES (?, ?, 50, ?, 2, ?)").params(ref, "ORD" + id, time, status).update();
        jdbc.sql("INSERT INTO TT_TS_FB_INVOICE_DETAIL VALUES (?, ?)").params(ref, invoice).update();
        if (id != 1) {
            jdbc.sql("INSERT INTO TT_TS_FB_SEGMENT_DETAIL VALUES (?, 1, '2026-03-01 00:00:00', ?)").params(ref, "PNR" + id).update();
        }
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER VALUES (?, ?, ?, ?)").params(id, "ORD" + id, agency, branch).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_CUSTOMER VALUES (?, 'Adam', ?, ?, ?, ?)")
                .params(id, "Doe" + id, customerType, "adam" + id + "@mail.com", "10" + id).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF VALUES (?, ?)").params(id, orderType).update();
        jdbc.sql("INSERT INTO TT_TS_FB_PASSENGER_DETAIL VALUES (?)").params(ref).update();
        jdbc.sql("INSERT INTO TT_TS_FB_PAX_SEG_BOOK_DETAIL VALUES (?, ?)").params(ref, "TK" + id).update();
    }

    private static BookingReportRequest january(List<Integer> branches, List<Integer> agencies) {
        return filtered(branches, agencies, null, null, null, null, null, null, null, null, null, null);
    }

    private static BookingReportRequest filtered(List<Integer> branches, List<Integer> agencies, String email,
                                                 String clientName, String phone, String startTrip, String endTrip,
                                                 String invoice, String ref, String pnr, String ticket, String status) {
        return new BookingReportRequest(branches, agencies, "2026-01-01", "2026-01-31", email, clientName, phone, startTrip,
                endTrip, invoice, ref, pnr, ticket, status);
    }

    private PaginatedResponse<BookingReportRow> all(BookingReportRequest request) {
        return service.search(SUPER_ADMIN, request, 1, 10);
    }

    private static List<String> refs(PaginatedResponse<BookingReportRow> page) {
        return page.payload().stream().map(BookingReportRow::bookingRefNo).toList();
    }

    @Test
    void bookingsOfTheAgenciesNewestFirst() {
        PaginatedResponse<BookingReportRow> page = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), null, null);
        assertThat(refs(page)).containsExactly("FB2", "FB3", "FB1");
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload().get(2)).isEqualTo(new BookingReportRow("Cairo", "Nile", "FB1", "INV1", "Adam Doe1",
                "2026-01-10 10:00:00.0", "2026-02-01 08:30:00.0", 2, "Sara", "Booked", 0, 1, "ORD1"));
        assertThat(page.payload().getFirst().status()).isEqualTo("Cancelled");
        assertThat(page.payload().getFirst().invoiceNo()).isNull();
    }

    @Test
    void pagesAndOwners() {
        PaginatedResponse<BookingReportRow> second = service.search(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)), 2, 2);
        assertThat(refs(second)).containsExactly("FB1");
        assertThat(second.total()).isEqualTo(3);
        PaginatedResponse<BookingReportRow> own = all(january(List.of(10), List.of()));
        assertThat(refs(own)).containsExactly("FB4");
        assertThat(own.payload().getFirst().agencyName()).isNull();
        assertThat(own.payload().getFirst().branchName()).isEqualTo("Cairo");
        assertThat(all(january(List.of(20), List.of())).total()).isZero();
        assertThat(refs(all(january(List.of(10, 20), List.of(21))))).containsExactly("FB3");
        assertThat(refs(service.search(BRANCH_ADMIN, january(List.of(10, 20), List.of(ALL)), 1, 10)))
                .containsExactly("FB2", "FB1");
    }

    @Test
    void filters() {
        List<Integer> b = List.of(10, 20);
        List<Integer> a = List.of(ALL);
        assertThat(refs(all(filtered(b, a, "ADAM3@mail.com", null, null, null, null, null, null, null, null, null))))
                .containsExactly("FB3");
        assertThat(refs(all(filtered(b, a, null, "adam doe", null, null, null, null, null, null, null, null))))
                .containsExactly("FB2", "FB3", "FB1");
        assertThat(refs(all(filtered(b, a, null, "Adam Doe2", null, null, null, null, null, null, null, null))))
                .containsExactly("FB2");
        assertThat(refs(all(filtered(b, a, null, "Adam_", null, null, null, null, null, null, null, null)))).isEmpty();
        assertThat(refs(all(filtered(b, a, null, null, "102", null, null, null, null, null, null, null))))
                .containsExactly("FB2");
        // a day of travel matches any time on that day, any segment
        assertThat(refs(all(filtered(b, a, null, null, null, "2026-02-05", null, null, null, null, null, null))))
                .containsExactly("FB1");
        assertThat(refs(all(filtered(b, a, null, null, null, null, "2026-03-01", null, null, null, null, null))))
                .containsExactly("FB2", "FB3");
        assertThat(refs(all(filtered(b, a, null, null, null, null, null, "INV3", null, null, null, null))))
                .containsExactly("FB3");
        assertThat(refs(all(filtered(b, a, null, null, null, null, null, null, "FB1", null, null, null))))
                .containsExactly("FB1");
        assertThat(refs(all(filtered(b, a, null, null, null, null, null, null, null, "PNR3", null, null))))
                .containsExactly("FB3");
        assertThat(refs(all(filtered(b, a, null, null, null, null, null, null, null, null, "TK2", null))))
                .containsExactly("FB2");
        assertThat(refs(all(filtered(b, a, null, null, null, null, null, null, null, null, null, "1"))))
                .containsExactly("FB3", "FB1");
    }

    @Test
    void writesTheLegacySpreadsheet() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN, january(List.of(10, 20), List.of(ALL)))).getSheet("Booking Report");
        assertThat(cells(sheet.getRow(0)).getFirst()).isEqualTo("Booking Report For Flight");
        assertThat(cells(sheet.getRow(2))).containsExactly("S.No", "Booking Ref No", "Invoice No", "Client/ Passenger Name",
                "Booking Date", "Client Type", "Trip Start Date", "No of Pax", "Agent Name", "Status", "Product Type",
                "Agency Name", "Branch Name");
        assertThat(cells(sheet.getRow(5))).containsExactly("3.0", "FB1", "INV1", "Adam Doe1", "2026-01-10", "Retail",
                "2026-02-01", "2.0", "Sara", "Booked", "Flight", "AGN11 Nile", "Cairo");
        assertThat(sheet.getRow(6)).isNull();

        Sheet own = workbook(service.excel(SUPER_ADMIN, january(List.of(10), List.of()))).getSheet("Booking Report");
        assertThat(cells(own.getRow(3)).get(11)).isEqualTo("");

        Sheet empty = workbook(service.excel(SUPER_ADMIN, january(List.of(20), List.of()))).getSheet("Booking Report");
        assertThat(cells(empty.getRow(0))).isEmpty();
        assertThat(cells(empty.getRow(2)).getFirst()).isEqualTo("S.No");
        assertThat(empty.getRow(3)).isNull();
    }
}
