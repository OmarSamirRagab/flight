package com.odeysys.admin.staff.repository;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.admin.staff.dto.StaffApprovalRequest;
import com.odeysys.admin.staff.dto.StaffDetails;
import com.odeysys.admin.staff.dto.StaffRequest;
import com.odeysys.admin.staff.dto.StaffRow;
import com.odeysys.admin.staff.dto.StaffSearchRequest;
import com.odeysys.admin.staff.service.StaffMailer;
import com.odeysys.admin.staff.service.StaffService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.messaging.repository.MailNotificationRepository;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.security.password.PasswordHistoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/** The staff rules and their SQL, run for real against an in-memory copy of the tables. */
class StaffSqlTest {

    private static final int CAIRO = 11;
    private static final int GIZA = 12;
    private static final int ODR = 13;
    private static final int EGYPT = 5;
    private static final StaffSearchRequest EVERYBODY = search(null, null, null, null, -1);

    private final AdminSessionUser superAdmin = user(1, 1);
    private final AdminSessionUser branchAdmin = user(2, 6);
    private final AdminSessionUser midofficeAdmin = user(3, 7);
    private final AdminSessionUser staffUser = user(4, 4);

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final PasswordHistoryService passwordHistory = mock(PasswordHistoryService.class);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private MailService mail;
    private StaffService service;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).userAlias("user" + id).build();
    }

    private static StaffSearchRequest search(String name, String userName, Integer branch, List<Integer> departments,
                                             int status) {
        return new StaffSearchRequest(name, userName, branch, departments, null, status);
    }

    private static StaffRequest request(int userType, String userName, List<Integer> branches, List<Integer> roles,
                                        Integer approvalStatus, String remarks) {
        return new StaffRequest(userType, List.of(EGYPT), branches, List.of(21, 22), roles, "Mona <Ali>",
                "mona@example.com", true, "+20-1000000000", null, true, null, userName, -1, approvalStatus, remarks);
    }

    private static StaffRequest newStaff(String userName) {
        return request(4, userName, List.of(CAIRO), List.of(31), null, null);
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE"
                        + ";NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_USER (USER_ID INT AUTO_INCREMENT(100) PRIMARY KEY, USER_ALIAS VARCHAR(100) NOT NULL UNIQUE,
                            PASSWORD VARCHAR(255) NOT NULL, TITLE INT DEFAULT 0, FIRST_NAME VARCHAR(100),
                            MOBILE_NUMBER VARCHAR(50), EMAIL VARCHAR(100), GENDER INT DEFAULT 0, MARITAL_STATUS INT DEFAULT 0,
                            USER_TYPE INT DEFAULT 1, CREATION_TIME DATETIME NOT NULL, LAST_MOD_TIME DATETIME NOT NULL,
                            USER_STATUS INT DEFAULT 1, DISABLE_SIGNIN INT DEFAULT 1, MOBILE_NUMBER1 VARCHAR(50),
                            APPROVAL_ID INT DEFAULT 0, IMPORT_PNR INT, TRANSFER_PNR INT DEFAULT 1,
                            USER_SCOPE_TYPE INT DEFAULT 0)""",
                """
                        CREATE TABLE TT_TS_USER_STAFF (USER_ID INT PRIMARY KEY, IS_UNDERCUT INT, DEPARTMENT INT,
                            UNDERCUT_BELOW_NET_PRICE INT, STAFF_CODE VARCHAR(45), DESIGNATION INT, STATUS TINYINT,
                            APPROVAL_USER_ID INT, APPROVAL_STATUS INT DEFAULT 0, APPROVAL_DATE DATETIME,
                            APPROVAL_REMARKS VARCHAR(225), APPROVAL_BY INT DEFAULT 0)""",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT NOT NULL, USER_ID INT NOT NULL, GROUP_FQN_NAME VARCHAR(500))",
                "CREATE TABLE TT_USER_OPERATING_COUNTRY_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_TS_STAFF_DEPARTMENT_MAPPING (USER_ID INT, CONTENT_ID INT, PRIMARY KEY (USER_ID, CONTENT_ID))",
                "CREATE TABLE TT_TS_DEPARTMENT (CONTENT_ID INT PRIMARY KEY, STATUS INT, APPROVAL_STATUS INT)",
                "CREATE TABLE TT_TS_ROLE (ROLE_ID INT PRIMARY KEY, ROLE_NAME VARCHAR(50), STATUS INT, APPROVAL_STATUS INT)",
                """
                        CREATE TABLE TT_TS_USER_ROLES (ID INT AUTO_INCREMENT PRIMARY KEY, USER_ID INT UNIQUE, ROLE_ID INT,
                            FOREIGN KEY (ROLE_ID) REFERENCES TT_TS_ROLE (ROLE_ID))""",
                "CREATE TABLE TT_TS_USER_ROLE_MAP (USER_ID INT, ROLE_ID INT, PRIMARY KEY (USER_ID, ROLE_ID))",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, BRAND VARCHAR(10))",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(50), INT_CODE INT, VALUE VARCHAR(50))",
                """
                        CREATE TABLE NDC_AUDIT_LOG (AUDIT_ID INT AUTO_INCREMENT PRIMARY KEY, MODULE INT NOT NULL,
                            ACTION_TYPE INT NOT NULL, USER_ID INT NOT NULL, CHANGES VARCHAR(4000), ACTION_MESSAGE VARCHAR(500) NOT NULL)""",
                """
                        CREATE TABLE TT_TS_EMAIL_NOTIFICATION (ID INT AUTO_INCREMENT PRIMARY KEY, MAIL_SUBJECT VARCHAR(255),
                            MAIL_TO_ADDRESS VARCHAR(255), MAIL_FROM_ADDRESS VARCHAR(255), MAIL_TEXT CLOB, MAIL_STATUS INT,
                            MAIL_INSERT_DATE DATETIME, ORGANIZATION_ID VARCHAR(50), EMAIL_OPERATION_TYPE INT)""",
                "INSERT INTO TT_ENUM_VALUES VALUES ('USER_TYPE', 4, 'StaffUser'), ('USER_TYPE', 8, 'MidOffice Staff')",
                "INSERT INTO TT_TS_DEPARTMENT VALUES (21, 1, 1), (22, 0, 1)",
                """
                        INSERT INTO TT_TS_ROLE VALUES (31, 'Sales', 1, 1), (32, 'Support', 1, 1), (33, 'BranchAdminRole', 1, 1),
                            (34, 'MidofficeStaffRole', 1, 1), (35, 'MidofficeAdminRole', 0, 1)""",
                "INSERT INTO TT_ORGANIZATION VALUES ('BR11', 11, '0'), ('BR12', 12, '0'), ('BR13', 13, '2')",
                "INSERT INTO TT_GROUP_USER_MAPPING (USER_ID, GROUP_ID) VALUES (2, 11), (3, 11), (4, 11)")
                .forEach(sql -> jdbc.sql(sql).update());

        mail = spy(new MailService(null, new MailNotificationRepository(jdbc)));
        doReturn(true).when(mail).sendHtml(any(), any(), any());
        AdminProperties properties = new AdminProperties("https://admin.example",
                new AdminProperties.Mail("noreply@example.com", "", ""), null, null);
        service = new StaffService(new StaffRepository(jdbc), passwordEncoder, passwordHistory,
                new AuditLog(jdbc, JsonMapper.builder().build()), new StaffMailer(mail, properties),
                new TransactionTemplate(new DataSourceTransactionManager(database)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private int create(AdminSessionUser by, StaffRequest request) {
        service.create(by, request);
        return jdbc.sql("SELECT USER_ID FROM TT_USER WHERE USER_ALIAS = ?").param(request.userName())
                .query(Integer.class).single();
    }

    private Map<String, Object> row(String table, int userId) {
        return jdbc.sql("SELECT * FROM " + table + " WHERE USER_ID = ?").param(userId).query().singleRow();
    }

    private List<Integer> ids(String column, String table, int userId) {
        return jdbc.sql("SELECT " + column + " FROM " + table + " WHERE USER_ID = ? ORDER BY 1").param(userId)
                .query(Integer.class).list();
    }

    private long count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    private List<String> audit() {
        return jdbc.sql("SELECT ACTION_TYPE || ' ' || ACTION_MESSAGE FROM NDC_AUDIT_LOG ORDER BY AUDIT_ID")
                .query(String.class).list();
    }

    @Test
    void createStoresAUserWaitingForApproval() {
        int id = create(superAdmin, newStaff("mona"));

        assertThat(row("TT_USER", id)).containsEntry("FIRST_NAME", "Mona <Ali>").containsEntry("USER_TYPE", 4)
                .containsEntry("MOBILE_NUMBER", "+20-1000000000").containsEntry("MOBILE_NUMBER1", "-")
                .containsEntry("USER_STATUS", 0).containsEntry("DISABLE_SIGNIN", 0).containsEntry("IMPORT_PNR", 1)
                .containsEntry("APPROVAL_ID", -1);
        assertThat(row("TT_TS_USER_STAFF", id)).containsEntry("STAFF_CODE", "EMP" + id).containsEntry("IS_UNDERCUT", 1)
                .containsEntry("UNDERCUT_BELOW_NET_PRICE", null).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_USER_ID", 0);
        assertThat(ids("GROUP_ID", "TT_GROUP_USER_MAPPING", id)).containsExactly(CAIRO);
        assertThat(ids("GROUP_ID", "TT_USER_OPERATING_COUNTRY_MAPPING", id)).containsExactly(EGYPT);
        assertThat(ids("CONTENT_ID", "TT_TS_STAFF_DEPARTMENT_MAPPING", id)).as("inactive ones dropped").containsExactly(21);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLES", id)).containsExactly(31);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLE_MAP", id)).containsExactly(31);
        assertThat(audit()).containsExactly("1 User user1 created new Staff ID: " + id + " with name mona");
    }

    @Test
    void thePasswordIsMailedButNotKept() {
        int id = create(superAdmin, newStaff("mona"));

        ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
        verify(passwordHistory).record(eq(id), password.capture());
        assertThat(passwordEncoder.matches(password.getValue(), (String) row("TT_USER", id).get("PASSWORD"))).isTrue();
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mail).sendHtml(eq("Mid-office User Credential for NDC Admin"), body.capture(), eq(List.of("mona@example.com")));
        String shown = HtmlUtils.htmlEscape(password.getValue());
        assertThat(body.getValue()).contains("Password: " + shown, "User Name: mona", "Mona &lt;Ali&gt;,",
                "href=\"https://admin.example\"").doesNotContain("xxlogin", "xxuser", "xxpassword", "xxdate");
        Map<String, Object> kept = jdbc.sql("SELECT CAST(MAIL_TEXT AS VARCHAR) T, ORGANIZATION_ID, MAIL_STATUS FROM TT_TS_EMAIL_NOTIFICATION")
                .query().singleRow();
        assertThat((String) kept.get("T")).contains("Password: ********").doesNotContain(shown);
        assertThat(kept).containsEntry("ORGANIZATION_ID", "BR11").containsEntry("MAIL_STATUS", 1);
        assertThat(jdbc.sql("SELECT CHANGES FROM NDC_AUDIT_LOG").query(String.class).single())
                .startsWith("{\"New\":{").doesNotContain("assword");
    }

    @Test
    void theCreatorDecidesTheUserType() {
        assertThat(row("TT_USER", create(branchAdmin, request(6, "a", List.of(CAIRO), List.of(31), null, null))))
                .containsEntry("USER_TYPE", 4);
        int midofficeStaff = create(midofficeAdmin, request(7, "b", List.of(CAIRO), null, null, null));
        assertThat(row("TT_USER", midofficeStaff)).containsEntry("USER_TYPE", 8);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLES", midofficeStaff)).containsExactly(34);
        assertThat(row("TT_TS_USER_STAFF", midofficeStaff)).containsEntry("APPROVAL_USER_ID", 3);
        assertThat(row("TT_USER", create(user(5, 8), request(4, "d", List.of(CAIRO), List.of(31), null, null))))
                .as("what the form offers mid-office staff").containsEntry("USER_TYPE", 4);
        int admin = create(superAdmin, request(6, "c", List.of(CAIRO), null, null, null));
        assertThat(row("TT_USER", admin)).containsEntry("USER_TYPE", 6);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLES", admin)).containsExactly(33);
    }

    @Test
    void createRefusesWhatLegacyRefuses() {
        create(superAdmin, newStaff("mona"));
        assertThatThrownBy(() -> service.create(superAdmin, newStaff("mona"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.create(superAdmin, newStaff("a@b"))).hasMessageContaining("mustn't contain");
        assertThatThrownBy(() -> service.create(superAdmin, request(1, "x", List.of(CAIRO), List.of(31), null, null)))
                .isInstanceOf(BadRequestException.class).hasMessage("Invalid value for 'userType'");
        assertThatThrownBy(() -> service.create(superAdmin, request(4, "x", List.of(CAIRO), List.of(), null, null)))
                .hasMessage("User roles should be provided");
        assertThatThrownBy(() -> service.create(branchAdmin, request(6, "x", List.of(CAIRO), null, null, null)))
                .as("no branch admin role for a staff user").hasMessage("User roles should be provided");
        StaffRequest badPhone = new StaffRequest(4, List.of(EGYPT), List.of(CAIRO), List.of(), List.of(31), "M",
                "m@example.com", null, "01000", null, null, null, "x", null, null, null);
        assertThatThrownBy(() -> service.create(superAdmin, badPhone)).hasMessageContaining("primary phone");
        assertThat(count("TT_USER")).isEqualTo(1);
    }

    @Test
    void aFailedCreateLeavesNothingAndMailsNothing() {
        assertThatThrownBy(() -> service.create(superAdmin, request(4, "x", List.of(CAIRO), List.of(999), null, null)))
                .isInstanceOf(BadRequestException.class).hasMessage("Staff cannot be saved. Please try again.");
        doThrow(new IllegalStateException("history")).when(passwordHistory).record(anyInt(), anyString());
        assertThatThrownBy(() -> service.create(superAdmin, newStaff("y"))).isInstanceOf(IllegalStateException.class);

        assertThat(List.of(count("TT_USER"), count("TT_TS_USER_STAFF"), count("NDC_AUDIT_LOG"))).containsOnly(0L);
        verify(mail, never()).sendHtml(any(), any(), any());
    }

    @Test
    void updateReplacesEverythingAndDecides() {
        int id = create(superAdmin, newStaff("mona"));
        String hash = (String) row("TT_USER", id).get("PASSWORD");
        service.update(superAdmin, id, new StaffRequest(4, List.of(EGYPT, 6), List.of(ODR), List.of(), List.of(32, 31),
                "Mona", "new@example.com", null, "+20-1", "+20-2", false, false, "mona2", null, 1, "fine"));

        assertThat(row("TT_USER", id)).containsEntry("USER_ALIAS", "mona2").containsEntry("DISABLE_SIGNIN", 1)
                .containsEntry("USER_STATUS", 1).containsEntry("IMPORT_PNR", null).containsEntry("USER_SCOPE_TYPE", 1)
                .containsEntry("PASSWORD", hash).containsEntry("MOBILE_NUMBER1", "+20-2");
        assertThat(row("TT_TS_USER_STAFF", id)).containsEntry("APPROVAL_BY", 1).containsEntry("APPROVAL_REMARKS", "fine")
                .containsEntry("IS_UNDERCUT", 0);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLES", id)).containsExactly(32);
        assertThat(ids("ROLE_ID", "TT_TS_USER_ROLE_MAP", id)).containsExactly(31, 32);
        assertThat(service.get(superAdmin, id)).isEqualTo(new StaffDetails(4, List.of(EGYPT, 6), List.of(ODR), List.of(), 0,
                List.of(32), "Mona", "new@example.com", false, "+20-1", "+20-2", false, false, "mona2", 0, 1, "fine"));
        assertThat(audit()).hasSize(3).last().isEqualTo("5 User user1 approved Staff ID: " + id + " with name mona2");
        assertThat(jdbc.sql("SELECT CHANGES FROM NDC_AUDIT_LOG WHERE ACTION_TYPE = 2").query(String.class).single())
                .startsWith("{\"current\":{").contains("\"userName\":\"mona2\"", "\"old\":{", "\"userName\":\"mona\"");

        service.update(superAdmin, id, request(4, "mona2", List.of(ODR, GIZA), List.of(31), 0, "again"));
        assertThat(row("TT_USER", id)).containsEntry("DISABLE_SIGNIN", 0).containsEntry("USER_SCOPE_TYPE", 0);
        assertThat(row("TT_TS_USER_STAFF", id)).containsEntry("APPROVAL_STATUS", 0).containsEntry("APPROVAL_BY", 0)
                .containsEntry("APPROVAL_DATE", null);
    }

    @Test
    void updateChecksItsInput() {
        int id = create(superAdmin, newStaff("mona"));
        create(superAdmin, newStaff("omar"));
        assertThatThrownBy(() -> service.update(superAdmin, 999, request(4, "x", List.of(CAIRO), List.of(31), 1, "r")))
                .isInstanceOf(NotFoundException.class).hasMessage("Staff with id 999 not found.");
        assertThatThrownBy(() -> service.update(superAdmin, id, newStaff("mona"))).hasMessage("Approval status is required");
        assertThatThrownBy(() -> service.update(superAdmin, id, request(4, "mona", List.of(CAIRO), List.of(31), 1, " ")))
                .hasMessage("Remarks is required");
        assertThatThrownBy(() -> service.update(superAdmin, id, request(4, "mona", List.of(CAIRO), List.of(31), 3, "r")))
                .hasMessage("Invalid value for 'approvalStatus'");
        assertThatThrownBy(() -> service.update(superAdmin, id, request(4, "omar", List.of(CAIRO), List.of(31), 1, "r")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.update(superAdmin, id, request(4, "mona", List.of(GIZA), List.of(999), 1, "r")))
                .hasMessage("Staff cannot be updated. Please try again.");
        assertThat(ids("GROUP_ID", "TT_GROUP_USER_MAPPING", id)).as("rolled back").containsExactly(CAIRO);
    }

    @Test
    void aStaffUserCannotPromoteAnybody() {
        int id = create(superAdmin, newStaff("mona"));
        service.update(staffUser, id, request(6, "mona", List.of(CAIRO), List.of(31), 0, "r"));
        assertThat(row("TT_USER", id)).containsEntry("USER_TYPE", 4);
    }

    @Test
    void approveRejectAndStatus() {
        int id = create(superAdmin, newStaff("mona"));
        service.approveOrReject(superAdmin, id, new StaffApprovalRequest(1, " ok "));
        assertThat(row("TT_USER", id)).containsEntry("DISABLE_SIGNIN", 1).containsEntry("USER_STATUS", 1);
        assertThat(row("TT_TS_USER_STAFF", id)).containsEntry("APPROVAL_REMARKS", "ok").containsEntry("APPROVAL_BY", 1);
        verify(mail).sendHtml(eq("User Credentials for Approve"), any(), eq(List.of("mona@example.com")));

        service.changeStatus(superAdmin, id, 0);
        assertThat(row("TT_USER", id)).containsEntry("DISABLE_SIGNIN", 0).containsEntry("USER_STATUS", 1);
        service.changeStatus(superAdmin, id, 1);
        service.approveOrReject(superAdmin, id, new StaffApprovalRequest(2, null));
        assertThat(row("TT_USER", id)).containsEntry("DISABLE_SIGNIN", 0).containsEntry("USER_STATUS", 0);
        verify(mail).sendHtml(eq("User Credentials for Reject"), any(), any());
        assertThat(audit()).extracting(line -> line.substring(0, 1)).containsExactly("1", "5", "4", "3", "6");
        assertThat(jdbc.sql("SELECT CHANGES FROM NDC_AUDIT_LOG WHERE ACTION_TYPE = 5").query(String.class).single())
                .isEqualTo("{\"Approve\":1}");
        assertThatThrownBy(() -> service.changeStatus(superAdmin, 999, 1)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchFiltersAndPages() {
        int mona = create(superAdmin, newStaff("mona"));
        int omar = create(superAdmin, request(4, "omar_1", List.of(CAIRO, GIZA), List.of(32), null, null));
        service.approveOrReject(superAdmin, omar, new StaffApprovalRequest(1, ""));

        assertThat(service.search(superAdmin, EVERYBODY, null, null).payload()).containsExactly(
                new StaffRow(mona, "Mona <Ali>", "mona", 0, 0, "StaffUser", "Sales"),
                new StaffRow(omar, "Mona <Ali>", "omar_1", 1, 1, "StaffUser", "Support"));
        assertThat(service.search(superAdmin, EVERYBODY, 2, 1)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(2);
            assertThat(page.payload()).extracting(StaffRow::staffId).containsExactly(omar);
        });
        assertThat(found(superAdmin, search(null, null, null, null, 1))).containsExactly(omar);
        assertThat(found(superAdmin, search("Mona", "omar_", GIZA, List.of(21), -1))).containsExactly(omar);
        assertThat(found(superAdmin, search(null, "mar%1", null, null, -1))).isEmpty();
        assertThat(found(superAdmin, search(null, null, null, List.of(22), -1))).isEmpty();
    }

    @Test
    void adminsReachOnlyStaffOfTheirBranchesAndType() {
        int cairo = create(superAdmin, newStaff("cairo"));
        int giza = create(superAdmin, request(4, "giza", List.of(GIZA), List.of(31), null, null));
        int midoffice = create(superAdmin, request(8, "midoffice", List.of(CAIRO), null, null, null));

        assertThat(found(branchAdmin, EVERYBODY)).containsExactly(cairo);
        assertThat(found(midofficeAdmin, EVERYBODY)).containsExactly(midoffice);
        assertThat(found(staffUser, EVERYBODY)).containsExactly(cairo, midoffice);
        assertThat(found(branchAdmin, search(null, null, GIZA, null, -1))).isEmpty();
        assertThat(service.get(branchAdmin, cairo).userName()).isEqualTo("cairo");
        assertThat(service.get(branchAdmin, giza)).isEqualTo(StaffDetails.UNKNOWN);
        assertThatThrownBy(() -> service.changeStatus(branchAdmin, giza, 1)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.approveOrReject(branchAdmin, midoffice, new StaffApprovalRequest(1, "")))
                .isInstanceOf(NotFoundException.class);
    }

    private List<Integer> found(AdminSessionUser user, StaffSearchRequest filter) {
        return service.search(user, filter, 1, 10).payload().stream().map(StaffRow::staffId).toList();
    }

    @Test
    void userNameExists() {
        int id = create(superAdmin, newStaff("mona"));
        assertThat(service.userNameExists("mona", null)).isTrue();
        assertThat(service.userNameExists("mona", id)).isFalse();
        assertThat(service.userNameExists("mona", 999)).isTrue();
        assertThat(service.userNameExists("other", null)).isFalse();
    }
}
