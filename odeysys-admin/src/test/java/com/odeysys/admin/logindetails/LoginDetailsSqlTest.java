package com.odeysys.admin.logindetails;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.logindetails.dto.LoginDetails;
import com.odeysys.admin.logindetails.dto.LoginDetailsRequest;
import com.odeysys.admin.logindetails.repository.LoginDetailsRepository;
import com.odeysys.admin.logindetails.service.LoginDetailsService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.web.PaginatedResponse;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static com.odeysys.admin.report.ReportSheets.cells;
import static com.odeysys.admin.report.ReportSheets.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The login details with their SQL, run for real against an in-memory copy of the tables. */
class LoginDetailsSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).build();

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private LoginDetailsService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_AGENT_LOGIN_DETAILS (ID INT AUTO_INCREMENT PRIMARY KEY, AGENCY_ID INT NOT NULL,
                            AGENCY_NAME VARCHAR(100) NOT NULL, AGENT_ID INT NOT NULL, AGENT_NAME VARCHAR(50) NOT NULL,
                            LOGIN_TIME DATETIME NOT NULL, IP_ADDRESS VARCHAR(40), AGENCY_CODE VARCHAR(10) NOT NULL)""",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (11, 'Nile', 10), (21, 'Delta', 20)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)")
                .forEach(sql -> jdbc.sql(sql).update());
        login(11, "Nile", 101, "Zoe", "2026-01-01T00:00:00", "1.1.1.1");
        login(21, "Delta", 201, "Bob", "2026-01-02T08:30:00", null);
        login(11, "Nile", 102, "Adam", "2026-01-02T09:00:00", "1.1.1.2");
        login(11, "Nile", 101, "Amy", "2026-01-03T23:59:59", "1.1.1.1");
        login(11, "Nile", 101, "Amy", "2026-01-04T00:00:00", "1.1.1.1");
    }

    private void login(int agency, String agencyName, int agent, String name, String time, String ip) {
        jdbc.sql("INSERT INTO TT_AGENT_LOGIN_DETAILS (AGENCY_ID, AGENCY_NAME, AGENT_ID, AGENT_NAME, LOGIN_TIME, IP_ADDRESS, AGENCY_CODE)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(agency, agencyName, agent, name, LocalDateTime.parse(time), ip, "AGN" + agency).update();
        service = new LoginDetailsService(new LoginDetailsRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static LoginDetailsRequest request(int type, List<Integer> agencies, List<Integer> agents, Integer size, Integer page) {
        return new LoginDetailsRequest(1, type, "01/01/2026", "01/03/2026", agencies, agents, false, false, size, page);
    }

    @Test
    void countsTheLoginsOfEachAgent() {
        PaginatedResponse<LoginDetails> all = service.search(SUPER_ADMIN, request(0, null, null, 10, 1));
        assertThat(all.total()).isEqualTo(3);
        assertThat(all.payload()).containsExactly(
                new LoginDetails("Delta", "AGN21", "Bob", null, null, 1L, null),
                new LoginDetails("Nile", "AGN11", "Adam", null, null, 1L, null),
                new LoginDetails("Nile", "AGN11", "Amy", null, null, 2L, null));
        PaginatedResponse<LoginDetails> second = service.search(SUPER_ADMIN, request(0, null, null, 2, 2));
        assertThat(second.total()).isEqualTo(3);
        assertThat(second.payload()).extracting(LoginDetails::agencyStaff).containsExactly("Amy");
    }

    @Test
    void listsEveryLogin() {
        PaginatedResponse<LoginDetails> all = service.search(SUPER_ADMIN, request(1, List.of(), List.of(), null, null));
        assertThat(all.total()).isEqualTo(4);
        assertThat(all.payload().getFirst())
                .isEqualTo(new LoginDetails("Nile", "AGN11", "Amy", "2026-01-03", "23:59:59", null, "1.1.1.1"));
        assertThat(all.payload().getLast())
                .isEqualTo(new LoginDetails("Nile", "AGN11", "Zoe", "2026-01-01", "00:00:00", null, "1.1.1.1"));
        assertThat(service.search(SUPER_ADMIN, request(1, List.of(11), null, 10, 1)).total()).isEqualTo(3);
        assertThat(service.search(SUPER_ADMIN, request(1, List.of(11), List.of(102), 10, 1)).total()).isEqualTo(1);
    }

    @Test
    void theAllFlagsIgnoreTheIds() {
        LoginDetailsRequest everything = new LoginDetailsRequest(1, 1, "01/01/2026", "01/04/2026", List.of(21), List.of(201), true,
                true, 10, 1);
        assertThat(service.search(SUPER_ADMIN, everything).total()).isEqualTo(5);
    }

    @Test
    void aBranchAdminHasOnlyTheirAgencies() {
        assertThat(service.search(BRANCH_ADMIN, request(0, null, null, 10, 1)).payload()).extracting(LoginDetails::agencyStaff)
                .containsExactly("Adam", "Amy");
        assertThat(service.search(BRANCH_ADMIN, request(1, List.of(21), null, 10, 1)).total()).isZero();
        assertThat(service.search(BRANCH_ADMIN, request(1, null, List.of(201), 10, 1)).total()).isZero();
    }

    @Test
    void today() {
        LoginDetailsRequest today = new LoginDetailsRequest(0, 0, null, null, null, null, false, false, 10, 1);
        assertThat(service.search(SUPER_ADMIN, today)).isEqualTo(new PaginatedResponse<>(List.of(), 0));
        login(11, "Nile", 101, "Amy", LocalDateTime.now().withNano(0).toString(), null);
        assertThat(service.search(SUPER_ADMIN, today).total()).isEqualTo(1);
    }

    @Test
    void aRangeNeedsBothDays() {
        for (String day : new String[]{null, "", "2026-01-01", "13/01/2026"}) {
            LoginDetailsRequest request = new LoginDetailsRequest(1, 0, "01/01/2026", day, null, null, false, false, 10, 1);
            assertThatThrownBy(() -> service.search(SUPER_ADMIN, request)).isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("endDate");
        }
    }

    @Test
    void writesEveryMatch() throws Exception {
        Sheet summary = workbook(service.excel(SUPER_ADMIN, request(0, null, null, 1, 1))).getSheet("Agent Login Summary Report");
        assertThat(summary.getRow(1).getCell(1).getStringCellValue()).startsWith("ALL AGENT LOGIN DETAILS DOWNLOAD AT 2");
        assertThat(summary.getMergedRegion(0).formatAsString()).isEqualTo("B2:D2");
        assertThat(cells(summary.getRow(3))).containsExactly("Agency Name", "Agency Code", "Agency Staff", "No of Logins");
        assertThat(cells(summary.getRow(6))).containsExactly("Nile", "AGN11", "Amy", "2");
        Sheet detailed = workbook(service.excel(SUPER_ADMIN, request(1, null, null, 1, 1))).getSheet("Agent Login Detailed Report");
        assertThat(detailed.getLastRowNum()).isEqualTo(7);
        assertThat(cells(detailed.getRow(6))).containsExactly("Delta", "AGN21", "Bob", "2026-01-02", "08:30:00", "");
    }
}
