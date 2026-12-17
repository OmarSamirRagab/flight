package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.AgencyCategory;
import com.odeysys.admin.report.dto.TransferPnrRequest;
import com.odeysys.admin.report.dto.TransferPnrRow;
import com.odeysys.admin.report.repository.AgencyCategoryRepository;
import com.odeysys.admin.report.repository.FinanceReportRepository;
import com.odeysys.admin.report.repository.ReportOwners;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.repository.TransferPnrRepository;
import com.odeysys.admin.report.service.AgencyCategoryService;
import com.odeysys.admin.report.service.ReportScopeService;
import com.odeysys.admin.report.service.TransferPnrService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ForbiddenException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The transfer PNR report and the agency categories with their SQL, run against an in-memory copy of the tables. */
class TransferPnrSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final int ALL = ReportOwners.ALL_AGENCIES;

    private EmbeddedDatabase database;
    private TransferPnrService transfers;
    private AgencyCategoryService categories;
    private FinanceReportRepository finance;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        JdbcClient jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_TRANSFER_PNR_REQUEST (ID INT, FB_BOOKING_REF_NO VARCHAR(50), PNR VARCHAR(50),
                            FROM_AGENCY VARCHAR(50), TO_AGENCY VARCHAR(50), TRANSFER_PNR_REQUEST_STATUS INT, CREATION_TIME DATETIME,
                            CREATED_BY INT, LAST_MOD_TIME DATETIME)""",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(45), INT_CODE INT, VALUE VARCHAR(45))",
                "CREATE TABLE TT_TS_FLIGHT_BOOK (FB_BOOKING_REF_NO VARCHAR(45), BOOKING_STATUS INT)",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100))",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_AGENCY_ASSIGNED_ATTRIBUTES (AGENCY_ID INT, ATTRIBUTE_ASSIGNMENT_ID INT)",
                "CREATE TABLE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID INT, CATEGORY_ATTRIBUTE_ID INT, STATUS INT)",
                "CREATE TABLE TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ATTRIBUTE_ID INT, ATTRIBUTE_NAME VARCHAR(255), CATEGORY_ID INT)",
                "CREATE TABLE TT_ORG_CATEGORIES (CATEGORY_ID INT, CATEGORY_NAME VARCHAR(255))",
                """
                        INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 2, 1, 1), ('BRN20', 20, 2, 1, 1), ('BRN30', 30, 2, 1, 1),
                            ('AGN11', 11, 3, 1, 1), ('AGN21', 21, 3, 1, 1), ('AGN31', 31, 3, 1, 1), ('AGN32', 32, 3, 1, 1)""",
                """
                        INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (30, 'Alex', NULL),
                            (11, 'Nile', 10), (21, 'Pyramid', 20), (31, 'Sea', 30), (32, 'Port', 30)""",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)",
                "INSERT INTO TT_USER VALUES (50, 'Sara')",
                """
                        INSERT INTO TT_ENUM_VALUES VALUES ('TRANSFER_PNR_REQUEST_STATUS', 1, 'Approved'),
                            ('BOOKING_STATUS', 1, 'Booked')""",
                "INSERT INTO TT_TS_FLIGHT_BOOK VALUES ('FB1', 1), ('FB2', 1), ('FB3', 1), ('FB4', 1)",
                """
                        INSERT INTO TT_TS_TRANSFER_PNR_REQUEST VALUES
                        (1, 'FB1', 'P1', 'AGN11', 'AGN21', 1, '2026-01-10 10:00:00', 50, '2026-01-10 11:00:00'),
                        (2, 'FB2', 'P2', 'AGN31', 'AGN11', 1, '2026-01-11 10:00:00', 50, '2026-01-12 11:00:00'),
                        (3, 'FB3', 'P3', 'AGN31', 'AGN32', 1, '2026-01-12 10:00:00', 50, '2026-01-11 11:00:00'),
                        (4, 'FB4', 'P4', 'AGN11', 'AGN31', 1, '2026-02-12 10:00:00', 50, '2026-02-12 11:00:00')""",
                "INSERT INTO TT_ORG_CATEGORIES VALUES (1, 'Tier'), (2, 'Region')",
                "INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES VALUES (11, 'Gold', 1), (12, 'Silver', 1), (21, 'North', 2), (22, 'South', 2)",
                "INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS VALUES (100, 12, 1), (101, 11, 1), (102, 21, 1), (103, 22, 0)",
                "INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES VALUES (11, 100), (11, 101), (11, 102), (11, 103), (21, 100)")
                .forEach(sql -> jdbc.sql(sql).update());
        transfers = new TransferPnrService(new TransferPnrRepository(jdbc), new ReportScopeService(new ReportScopeRepository(jdbc)));
        categories = new AgencyCategoryService(new AgencyCategoryRepository(jdbc));
        finance = new FinanceReportRepository(jdbc, new org.springframework.jdbc.core.JdbcTemplate(database));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static TransferPnrRequest january(List<Integer> branches, List<Integer> agencies) {
        return new TransferPnrRequest(branches, agencies, "01-01-2026", "31-01-2026");
    }

    private List<String> refs(AdminSessionUser user, TransferPnrRequest request) {
        return transfers.search(user, request, null, null).payload().stream().map(TransferPnrRow::bookingRef).toList();
    }

    @Test
    void transfersFromOrToTheBranchesAgenciesLastChangedFirst() {
        PaginatedResponse<TransferPnrRow> page = transfers.search(SUPER_ADMIN, january(List.of(10), List.of(ALL)), 1, 10);
        assertThat(page.payload()).containsExactly(
                new TransferPnrRow("FB2", "P2", "AGN31", "Sea", "AGN11", "Nile", "2026-01-12 11:00:00.0", "Approved", "Sara"),
                new TransferPnrRow("FB1", "P1", "AGN11", "Nile", "AGN21", "Pyramid", "2026-01-10 11:00:00.0", "Approved", "Sara"));
        assertThat(page.total()).isEqualTo(2);
        assertThat(refs(SUPER_ADMIN, january(List.of(10), List.of()))).containsExactly("FB2", "FB1");
        assertThat(refs(SUPER_ADMIN, january(List.of(ALL), List.of(ALL)))).containsExactly("FB2", "FB3", "FB1");
        // chosen agencies: either side, whatever the branches
        assertThat(refs(SUPER_ADMIN, january(List.of(20), List.of(32)))).containsExactly("FB3");
        assertThat(refs(SUPER_ADMIN, january(List.of(30), List.of(ALL)))).containsExactly("FB2", "FB3");
        PaginatedResponse<TransferPnrRow> second = transfers.search(SUPER_ADMIN, january(List.of(ALL), List.of(ALL)), 2, 2);
        assertThat(second.payload()).extracting(TransferPnrRow::bookingRef).containsExactly("FB1");
        assertThat(second.total()).isEqualTo(3);
    }

    @Test
    void aBranchAdminSeesTheirBranchOnly() {
        assertThat(refs(BRANCH_ADMIN, january(List.of(ALL), List.of(ALL)))).containsExactly("FB2", "FB1");
        assertThatThrownBy(() -> refs(BRANCH_ADMIN, january(List.of(30), List.of(ALL)))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> refs(SUPER_ADMIN, new TransferPnrRequest(List.of(10), List.of(ALL), "2026-01-01", "31-01-2026")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void writesTheLegacySpreadsheet() throws Exception {
        Sheet sheet = workbook(transfers.excel(SUPER_ADMIN, january(List.of(10), List.of(ALL)))).getSheet("Transfer Pnr Report");
        assertThat(cells(sheet.getRow(0))).containsExactly("Transfer Pnr Report");
        assertThat(sheet.getMergedRegion(0).getLastColumn()).isEqualTo(24);
        assertThat(cells(sheet.getRow(2))).containsExactly("ID", "Booking Reference", "Pnr Number", "From Agency Code",
                "From Agency Name", "To Agency Code", "To Agency Name", "Transfer Status", "Created By", "Timestamp");
        assertThat(cells(sheet.getRow(4))).containsExactly("#2", "FB1", "P1", "AGN11", "Nile", "AGN21", "Pyramid", "Approved",
                "Sara", "2026-01-10 11:00:00.0");
        Sheet empty = workbook(transfers.excel(SUPER_ADMIN, new TransferPnrRequest(List.of(10), List.of(ALL), "01-01-2025",
                "31-01-2025"))).getSheet("Transfer Pnr Report");
        assertThat(cells(empty.getRow(2)).getFirst()).isEqualTo("ID");
        assertThat(empty.getRow(3)).isNull();
    }

    @Test
    void listsTheActiveCategoriesOfAnAgency() {
        assertThat(categories.of("AGN11")).containsExactly(
                AgencyCategory.of(1, "Tier", List.of(new AgencyCategory.Attribute(11, "Gold"),
                        new AgencyCategory.Attribute(12, "Silver"))),
                AgencyCategory.of(2, "Region", List.of(new AgencyCategory.Attribute(21, "North"))));
        assertThat(categories.of("AGN11").getFirst().valueForExcel()).isEqualTo("Gold- Silver");
        assertThat(categories.of("AGN21")).extracting(AgencyCategory::valueForExcel).containsExactly("Silver");
        assertThat(categories.of("AGN31")).isEmpty();
        assertThat(categories.of("")).isEmpty();
    }

    @Test
    void findsTheFinanceReportsOrganizationCodes() {
        assertThat(finance.findCodes(List.of(30, 10, 11), 2)).containsExactly("BRN10", "BRN30");
        assertThat(finance.findCodes(List.of(32, 31, 10), 3)).containsExactly("AGN31", "AGN32");
        assertThat(finance.findCodes(List.of(), 2)).isEmpty();
    }
}
