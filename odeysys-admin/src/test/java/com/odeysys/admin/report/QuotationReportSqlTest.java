package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.QuotationReportRequest;
import com.odeysys.admin.report.dto.QuotationReportRow;
import com.odeysys.admin.report.repository.QuotationReportRepository;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.QuotationReportService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.web.PaginatedResponse;
import com.tt.odeysysportal.flight.model.FlightWidget;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.odeysys.admin.report.ReportSheets.cells;
import static com.odeysys.admin.report.ReportSheets.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The quotation report with its SQL, run for real against an in-memory copy of the tables; today is 2026-12-17. */
class QuotationReportSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final List<String> ALL_STATUSES = List.of("-1");

    private EmbeddedDatabase database;
    private QuotationReportService service;

    @BeforeEach
    void createTables() throws Exception {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        JdbcClient jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_QUOTATION (QUOTATION_ID VARCHAR(50), QUOTATION_TYPE INT, AGENCY_ID INT,
                            AGENCY_NAME VARCHAR(150), BRANCH_ID INT, CLIENT_NAME VARCHAR(100), CLIENT_EMAIL_ID VARCHAR(250),
                            CLIENT_COMPANY VARCHAR(150), STATUS INT, CREATION_TIME DATETIME, TRAVEL_DATE DATE, FLIGHT_WIDGET BLOB,
                            REMARK VARCHAR(500), QUOTATION_TOTAL_PRICE DOUBLE, QUOTATION_CURRENCY VARCHAR(25),
                            QUOTE_SAVE_FROM VARCHAR(50), CREATED_BY INT)""",
                "CREATE TABLE TT_TS_QUOTATION_CLIENT (QUOTATION_ID VARCHAR(50), MOBILE_NO VARCHAR(20))",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 2, 1, 1), ('BRN20', 20, 2, 1, 1), ('AGN11', 11, 3, 1, 1)",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (11, 'Nile', 10)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)",
                "INSERT INTO TT_TS_QUOTATION_CLIENT VALUES ('Q1', '100')")
                .forEach(sql -> jdbc.sql(sql).update());
        quote(jdbc, "Q1", 0, 11, "Nile", 10, "Adam Doe", "adam@mail.com", 0, "2026-12-17 10:20:30", "2026-12-20", widget("OneWay"));
        quote(jdbc, "Q2", 0, null, null, 10, "Bob", null, 2, "2026-12-17 11:00:00", null, null);
        quote(jdbc, "Q3", 1, 11, "Nile", 10, "Carl", "carl@x.org", 1, "2026-12-12 09:00:00", "2026-12-17", null);
        quote(jdbc, "Q4", 0, null, "Giza", 20, "Dina", null, 0, "2026-12-17 08:00:00", null, null);
        quote(jdbc, "Q5", 0, 11, "Nile", 10, "Eve_", null, 0, "2026-11-01 08:00:00", "2026-11-05", new byte[]{1, 2});
        service = new QuotationReportService(new QuotationReportRepository(jdbc),
                new ReportScopeService(new ReportScopeRepository(jdbc)),
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static byte[] widget(String tripType) throws Exception {
        FlightWidget widget = new FlightWidget();
        widget.tripType = tripType;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(widget);
        }
        return bytes.toByteArray();
    }

    private static void quote(JdbcClient jdbc, String id, int type, Integer agency, String agencyName, int branch, String client,
                              String email, int status, String created, String travel, byte[] widget) {
        jdbc.sql("INSERT INTO TT_TS_QUOTATION VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, NULL, 0, 'EGP', NULL, 0)")
                .params(id, type, agency, agencyName, branch, client, email, status, created, travel, widget).update();
    }

    private static QuotationReportRequest request(int branch, List<Integer> agencies, String quote, String name, String email,
                                                  int dateType, String from, String to, int duration, List<String> statuses) {
        return new QuotationReportRequest(branch, agencies, quote, name, null, email, dateType, from, to, null, duration,
                statuses);
    }

    private List<String> ids(QuotationReportRequest request) {
        return service.search(SUPER_ADMIN, request, null, null).payload().stream().map(QuotationReportRow::quotesNo).toList();
    }

    @Test
    void quotesOfTheAgenciesCreatedToday() {
        PaginatedResponse<QuotationReportRow> page = service.search(SUPER_ADMIN,
                request(10, List.of(11), "", "", "", 0, "", "", 0, ALL_STATUSES), 1, 10);
        assertThat(page.payload()).containsExactly(new QuotationReportRow("Q1", "Adam Doe", null, "100", "adam@mail.com",
                "2026-12-17 10:20:30.0", "2026-12-20 00:00:00.0", "Nile", 0, 0, "OneWay"));
        assertThat(page.total()).isEqualTo(1);
        // the branch's own quotes; every agency
        assertThat(ids(request(10, List.of(), "", "", "", 0, "", "", 0, ALL_STATUSES))).containsExactly("Q2");
        assertThat(ids(request(10, List.of(ReportOwners.ALL_AGENCIES), "", "", "", 0, "", "", 3, ALL_STATUSES)))
                .containsExactly("Q1", "Q3", "Q5");
        PaginatedResponse<QuotationReportRow> second = service.search(SUPER_ADMIN,
                request(10, List.of(11), "", "", "", 0, "", "", 3, ALL_STATUSES), 2, 2);
        assertThat(second.payload()).extracting(QuotationReportRow::quotesNo).containsExactly("Q5");
        assertThat(second.total()).isEqualTo(3);
    }

    @Test
    void filters() {
        List<Integer> agency = List.of(11);
        assertThat(ids(request(10, agency, "", "", "", 0, "", "", 1, ALL_STATUSES))).containsExactly("Q1", "Q3");
        assertThat(ids(request(10, agency, "", "", "", 1, "", "", 0, ALL_STATUSES))).containsExactly("Q3");
        assertThat(ids(request(10, agency, "", "", "", 0, "11/01/2026", "11/30/2026", 3, ALL_STATUSES))).containsExactly("Q5");
        assertThat(ids(request(10, agency, "", "", "", 1, "12/01/2026", "", 3, ALL_STATUSES))).containsExactly("Q1", "Q3");
        assertThat(ids(request(10, agency, "Q", "", "", 0, "", "", 3, List.of("1", "0")))).containsExactly("Q1", "Q3", "Q5");
        assertThat(ids(request(10, agency, "", "", "", 0, "", "", 3, List.of("1")))).containsExactly("Q3");
        assertThat(ids(request(10, agency, "Q3", "", "", 0, "", "", 3, List.of()))).containsExactly("Q3");
        assertThat(ids(request(10, agency, "", "Adam", "", 0, "", "", 3, null))).containsExactly("Q1");
        assertThat(ids(request(10, agency, "", "Eve_", "", 0, "", "", 3, null))).containsExactly("Q5");
        assertThat(ids(request(10, agency, "", "Ev_", "", 0, "", "", 3, null))).isEmpty();
        assertThat(ids(request(10, agency, "", "", "x.org", 0, "", "", 3, null))).containsExactly("Q3");
        assertThatThrownBy(() -> ids(request(10, agency, "", "", "", 0, "2026-12-01", "", 3, null)))
                .isInstanceOf(BadRequestException.class).hasMessage(QuotationReportService.BAD_DAY);
    }

    @Test
    void readsTheTripTypeOfFlightQuotesOnly() {
        List<QuotationReportRow> rows = service.search(SUPER_ADMIN,
                request(10, List.of(ReportOwners.ALL_AGENCIES), "", "", "", 0, "", "", 3, ALL_STATUSES), null, null).payload();
        assertThat(rows).extracting(QuotationReportRow::tripType).containsExactly("OneWay", "", "");
        assertThat(rows.get(1).travelDate()).isEqualTo("2026-12-17 00:00:00.0");
        assertThat(rows.get(1).mobileNo()).isNull();
    }

    @Test
    void aBranchAdminSeesOnlyTheirBranch() {
        assertThat(service.search(BRANCH_ADMIN, request(10, List.of(), "", "", "", 0, "", "", 0, ALL_STATUSES), null, null)
                .payload()).extracting(QuotationReportRow::quotesNo).containsExactly("Q2");
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, request(20, List.of(), "", "", "", 0, "", "", 0, ALL_STATUSES),
                null, null)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void writesTheLegacySpreadsheet() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN,
                request(10, List.of(ReportOwners.ALL_AGENCIES), "", "", "", 0, "", "", 3, ALL_STATUSES))).getSheet("Quote Report");
        assertThat(cells(sheet.getRow(0))).containsExactly(" Quote Report ", "", "");
        assertThat(cells(sheet.getRow(2))).containsExactly("Sn No.", "Quote No.", "Client/ Passenger Name", "Email Id",
                "Product Type", "Date Created", "Agent Name", "Status", "Travel Date");
        assertThat(cells(sheet.getRow(3))).containsExactly("1.0", "Q1", "Adam Doe", "adam@mail.com", "Flight", "2026-12-17",
                "Nile", "Open", "2026-12-20");
        assertThat(cells(sheet.getRow(4))).containsExactly("2.0", "Q3", "Carl", "carl@x.org", "Hotel", "2026-12-12", "Nile",
                "Booked", "2026-12-17");
        assertThat(sheet.getRow(6)).isNull();

        Sheet empty = workbook(service.excel(SUPER_ADMIN, request(20, List.of(11), "", "", "", 0, "", "", 0, ALL_STATUSES)))
                .getSheet("Quote Report");
        assertThat(empty.getRow(2)).isNull();
    }
}
