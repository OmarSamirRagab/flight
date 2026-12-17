package com.odeysys.admin.report;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.report.dto.PnrHistoryRequest;
import com.odeysys.admin.report.dto.PnrHistoryRow;
import com.odeysys.admin.report.repository.PnrHistoryRepository;
import com.odeysys.admin.report.repository.ReportScopeRepository;
import com.odeysys.admin.report.service.PnrHistoryService;
import com.odeysys.admin.report.service.ReportScopeService;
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

/** The PNR import history's SQL on an in-memory copy of legacy's view. */
class PnrHistorySqlTest {

    private static final AdminSessionUser ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser STAFF = AdminSessionUser.builder().userId(6).userType(4).userAlias("staff").build();

    private EmbeddedDatabase database;
    private PnrHistoryService history;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        JdbcClient jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE RV_PNRIMPORT_HISTORY (BRANCHNAME VARCHAR(100), AGENCYCODE VARCHAR(50), AGENCYNAME VARCHAR(100),
                            AGENTNAME VARCHAR(100), SP_PNR VARCHAR(20), SUPPLIERNAME VARCHAR(100), IMPORT_DATE_TIME DATETIME,
                            PCC_ID INT, PNR_CREATED_BY_OFFICE_ID VARCHAR(20), ID INT, AGENCY_ID VARCHAR(20), AGENT_ID INT,
                            BRANCH_ID VARCHAR(20))""",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, APPROVAL_STATUS INT, STATUS INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                """
                        INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 2, 1, 1), ('BRN20', 20, 2, 1, 1),
                            ('AGN11', 11, 3, 1, 1), ('AGN12', 12, 3, 0, 1), ('AGN21', 21, 3, 1, 1)""",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (11, 'Nile', 10), (12, 'Old', 10), (21, 'Pyramid', 20)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (20, 6)",
                """
                        INSERT INTO RV_PNRIMPORT_HISTORY VALUES
                        ('Cairo', 'AGN11', 'Nile', 'Adam', 'P1', 'Amadeus', '2026-01-10 10:22:33', 17, 'CAI1', 1, '11', 5, NULL),
                        ('Cairo', 'AGN11', 'Nile', 'Adam', 'P2', 'Amadeus', '2026-01-12 08:00:00', 17, NULL, 2, '11', 5, NULL),
                        ('Cairo', 'AGN12', 'Old', 'Bob', 'P3', NULL, '2026-01-11 09:00:00', NULL, NULL, 3, '12', 6, NULL),
                        ('Cairo', NULL, NULL, 'Sara', 'P4', 'Sabre', '2026-01-31 23:59:59', 18, NULL, 4, '0', 7, '10'),
                        ('Giza', 'AGN21', 'Pyramid', 'Omar', 'P5', 'Amadeus', '2026-01-15 12:00:00', 17, NULL, 5, '21', 8, NULL),
                        ('Cairo', NULL, NULL, 'Sara', 'P6', 'Sabre', '2026-02-01 00:00:00', 18, NULL, 6, '0', 7, '10')""")
                .forEach(sql -> jdbc.sql(sql).update());
        history = new PnrHistoryService(new PnrHistoryRepository(jdbc),
                new ReportScopeService(new ReportScopeRepository(jdbc)));
    }

    @AfterEach
    void dropDatabase() {
        database.shutdown();
    }

    private static PnrHistoryRequest request(List<Integer> branches, List<Integer> agencies) {
        return new PnrHistoryRequest(branches, agencies, "2026-01-01", "2026-01-31");
    }

    private static List<String> pnrs(PaginatedResponse<PnrHistoryRow> page) {
        return page.payload().stream().map(PnrHistoryRow::spPnr).toList();
    }

    @Test
    void listsTheChosenAgenciesWhateverTheBranchNewestFirst() {
        PaginatedResponse<PnrHistoryRow> page = history.search(ADMIN, request(List.of(20), List.of(11, 12)), 1, 10);
        assertThat(pnrs(page)).containsExactly("P2", "P3", "P1");
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload().get(2)).isEqualTo(new PnrHistoryRow("Cairo", "AGN11", "Nile", "Adam", "P1", "Amadeus",
                "2026-01-10 10:22:33.0", 17, "CAI1"));
        assertThat(page.payload().get(1).pccId()).isNull();
    }

    @Test
    void listsTheActiveAgenciesOfTheBranchesOrTheBranchesOwnImports() {
        assertThat(pnrs(history.search(ADMIN, request(List.of(10), List.of(-11)), 1, 10))).containsExactly("P2", "P1");
        PaginatedResponse<PnrHistoryRow> own = history.search(ADMIN, request(List.of(10), null), 1, 10);
        assertThat(pnrs(own)).containsExactly("P4");
        assertThat(own.total()).isEqualTo(1);
        assertThat(history.search(ADMIN, request(List.of(), List.of(11)), 1, 10).total()).isZero();
    }

    @Test
    void pagesFromOneOrListsEverythingWithoutAPageAndSize() {
        PaginatedResponse<PnrHistoryRow> second = history.search(ADMIN, request(List.of(10), List.of(11, 12)), 2, 2);
        assertThat(pnrs(second)).containsExactly("P1");
        assertThat(second.total()).isEqualTo(3);
        assertThat(pnrs(history.search(ADMIN, request(List.of(10), List.of(11, 12)), 0, 2))).hasSize(3);
        assertThat(pnrs(history.search(ADMIN, request(List.of(10), List.of(11, 12)), null, 2))).hasSize(3);
        assertThat(pnrs(history.search(ADMIN, request(List.of(10), List.of(11, 12)), null, null))).hasSize(3);
    }

    @Test
    void checksTheDaysAndTheScope() {
        assertThatThrownBy(() -> history.search(ADMIN, new PnrHistoryRequest(List.of(10), null, "2026-13-45", "2026-01-31"),
                1, 10)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> history.search(STAFF, request(List.of(10), List.of(-11)), 1, 10))
                .isInstanceOf(ForbiddenException.class);
        assertThat(pnrs(history.search(STAFF, request(List.of(20), List.of(-11)), 1, 10))).containsExactly("P5");
    }

    @Test
    void writesLegacysSheet() throws Exception {
        Sheet sheet = workbook(history.excel(ADMIN, request(List.of(10), List.of(11, 12)))).getSheet("pnrHistory");

        assertThat(sheet.getRow(0).getCell(0)).isNull();
        assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).startsWith("Pnr History Report ");
        assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("B1:I1");
        assertThat(cells(sheet.getRow(1))).containsExactly("Branch Name", "Agency Code", "Agency Name", "Agent Name", "SPNR",
                "Supplier Name", "Import Date", "PCC ID", "Office ID");
        assertThat(cells(sheet.getRow(4))).containsExactly("Cairo", "AGN11", "Nile", "Adam", "P1", "Amadeus",
                "2026-01-10 10:22:33.0", "17", "CAI1");
        assertThat(cells(sheet.getRow(3))).containsExactly("Cairo", "AGN12", "Old", "Bob", "P3", "", "2026-01-11 09:00:00.0",
                "", "");
        assertThat(sheet.getLastRowNum()).isEqualTo(4);
    }
}
