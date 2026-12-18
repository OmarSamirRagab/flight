package com.odeysys.admin.quote;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.quote.dto.MyQuote;
import com.odeysys.admin.quote.dto.MyQuotesRequest;
import com.odeysys.admin.quote.dto.RejectQuoteRequest;
import com.odeysys.admin.quote.repository.MyQuotesRepository;
import com.odeysys.admin.quote.service.MyQuotesService;
import com.odeysys.admin.report.repository.QuotationReportRepository;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.quotation.SavedOfferMapper;
import com.odeysys.common.quotation.SavedQuoteFlights;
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
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.UUID;

import static com.odeysys.admin.report.ReportSheets.cells;
import static com.odeysys.admin.report.ReportSheets.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** My Quotes with its SQL, run for real against an in-memory copy of the tables. */
class MyQuotesSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private MyQuotesService service;

    @BeforeEach
    void createTables() throws Exception {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_QUOTATION (QUOTATION_ID VARCHAR(50), QUOTATION_TYPE INT, AGENCY_ID INT,
                            AGENCY_NAME VARCHAR(150), BRANCH_ID INT, CLIENT_NAME VARCHAR(100), CLIENT_EMAIL_ID VARCHAR(250),
                            CLIENT_COMPANY VARCHAR(150), STATUS INT, CREATION_TIME DATETIME, TRAVEL_DATE DATE, FLIGHT_WIDGET BLOB,
                            REMARK VARCHAR(500), QUOTATION_TOTAL_PRICE DOUBLE, QUOTATION_CURRENCY VARCHAR(25),
                            QUOTE_SAVE_FROM VARCHAR(50), CREATED_BY INT, LAST_MOD_TIME DATETIME)""",
                "CREATE TABLE TT_TS_QUOTATION_CLIENT (QUOTATION_ID VARCHAR(50), MOBILE_NO VARCHAR(20))",
                """
                        CREATE TABLE TT_TS_QUOTATION_PRODUCTS (QUOTATION_ID VARCHAR(50), PRODUCT_SEQ INT, FLIGHTOPTION BLOB,
                            ROUNDTRIP_FLIGHTOPTION BLOB)""",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 2, 1, 1), ('BRN20', 20, 2, 1, 1), ('AGN11', 11, 3, 1, 1)",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (11, 'Nile', 10)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)",
                "INSERT INTO TT_TS_QUOTATION_CLIENT VALUES ('Q1', '100')",
                "INSERT INTO TT_TS_QUOTATION_PRODUCTS VALUES ('Q1', 1, X'ACED', NULL)")
                .forEach(sql -> jdbc.sql(sql).update());
        FlightWidget widget = new FlightWidget();
        widget.tripType = "OneWay";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(widget);
        }
        quote("Q1", 11, "Nile", 10, "Adam", 0, "2026-12-17 10:20:30", "2026-12-20", bytes.toByteArray());
        quote("Q2", null, null, 10, "Bob", 2, "2026-12-16 11:00:00", null, null);
        quote("Q3", 11, "Nile", 10, "Carl", 1, "2026-11-12 09:00:00", "2026-12-17", null);
        quote("Q4", null, "Giza", 20, "Dina", 0, "2026-12-17 08:00:00", null, null);
        service = new MyQuotesService(new QuotationReportRepository(jdbc), new MyQuotesRepository(jdbc),
                new ReportScopeService(new ReportScopeRepository(jdbc)),
                new SavedQuoteFlights(jdbc, new SavedOfferMapper(JsonMapper.builder().build())));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void quote(String id, Integer agency, String agencyName, int branch, String client, int status, String created,
                       String travel, byte[] widget) {
        jdbc.sql("INSERT INTO TT_TS_QUOTATION VALUES (?, 0, ?, ?, ?, ?, 'a@b.com', NULL, ?, ?, ?, ?, NULL, 12.5, 'EGP', 'FlightSearch', 7, NULL)")
                .params(id, agency, agencyName, branch, client, status, created, travel, widget).update();
    }

    private static MyQuotesRequest request(int branch, Integer agency, int dateType, String from, String to, List<String> statuses) {
        return new MyQuotesRequest(branch, agency, "", null, null, null, dateType, from, to, statuses);
    }

    private List<String> ids(MyQuotesRequest request) {
        return service.search(SUPER_ADMIN, request, null, null).payload().stream().map(MyQuote::quotesNo).toList();
    }

    @Test
    void everyQuoteOfTheBranch() {
        PaginatedResponse<MyQuote> page = service.search(SUPER_ADMIN, request(10, null, 0, null, null, List.of("-1")), 1, 2);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload()).containsExactly(
                new MyQuote(10, 11, null, "Q1", "Adam", null, "100", "a@b.com", "2026-12-17 10:20:30.0", "2026-12-20 00:00:00.0",
                        "Nile", 0, 0, "OneWay", 12.5, "EGP", "FlightSearch", 7, List.of()),
                new MyQuote(10, 0, null, "Q2", "Bob", null, "", "a@b.com", "2026-12-16 11:00:00.0", "", null, 2, 0, "", 12.5,
                        "EGP", "FlightSearch", 7, List.of()));
        assertThat(service.search(SUPER_ADMIN, request(10, 0, 0, null, null, List.of()), 2, 2).payload())
                .extracting(MyQuote::quotesNo).containsExactly("Q3");
    }

    @Test
    void filters() {
        assertThat(ids(request(10, 11, 0, null, null, null))).containsExactly("Q1", "Q3");
        assertThat(ids(request(10, null, 0, null, null, List.of("1", "2")))).containsExactly("Q2", "Q3");
        assertThat(ids(request(10, null, 0, "12/01/2026", "12/16/2026", null))).containsExactly("Q2");
        assertThat(ids(request(10, null, 1, "12/17/2026", null, null))).containsExactly("Q1", "Q3");
        assertThatThrownBy(() -> ids(request(10, null, 0, "2026-12-01", null, null))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void aBranchAdminHasOnlyTheirBranch() {
        assertThat(service.search(BRANCH_ADMIN, request(10, null, 0, null, null, null), null, null).total()).isEqualTo(3);
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, request(20, null, 0, null, null, null), null, null))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.reject(BRANCH_ADMIN, "Q4", new RejectQuoteRequest(1, 2))).isInstanceOf(NotFoundException.class);
        assertThat(status("Q4")).isEqualTo("0 null");
    }

    private String status(String id) {
        return jdbc.sql("SELECT STATUS, REMARK FROM TT_TS_QUOTATION WHERE QUOTATION_ID = ?").param(id)
                .query((rs, i) -> rs.getInt(1) + " " + rs.getString(2)).single();
    }

    @Test
    void rejects() {
        service.reject(BRANCH_ADMIN, "Q1", new RejectQuoteRequest(1, 2));
        assertThat(status("Q1")).isEqualTo("2 Changes & new quote issued");
        service.reject(SUPER_ADMIN, "Q4", new RejectQuoteRequest(6, 2));
        assertThat(status("Q4")).isEqualTo("2 Other");
        assertThat(status("Q3")).isEqualTo("1 null");
        assertThatThrownBy(() -> service.reject(SUPER_ADMIN, "Q9", new RejectQuoteRequest(1, 2))).isInstanceOf(NotFoundException.class);
    }

    @Test
    void writesEveryMatch() throws Exception {
        Sheet sheet = workbook(service.excel(SUPER_ADMIN, request(10, null, 0, null, null, null))).getSheet("Quote Report");
        assertThat(cells(sheet.getRow(3))).containsExactly("1.0", "Q1", "Adam", "a@b.com", "Flight", "2026-12-17", "Nile", "Open",
                "2026-12-20");
        assertThat(sheet.getLastRowNum()).isEqualTo(5);
    }
}
