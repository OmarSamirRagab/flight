package com.odeysys.admin.agency;

import com.odeysys.admin.agency.dto.AgenciesOfBranchesRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalRequest;
import com.odeysys.admin.agency.dto.AgencyApprovalResult;
import com.odeysys.admin.agency.dto.AgencyNameAndCode;
import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.dto.AgencyStaffOption;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.agency.service.AgencyApprovalService;
import com.odeysys.admin.agency.service.AgencyMailer;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.messaging.client.NdcMessagingClient;
import com.odeysys.common.messaging.service.MailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The agency drop-downs and the approval, run for real against an in-memory copy of the tables. */
class AgencySqlTest {

    private final AdminSessionUser superAdmin = user(1, 1);
    private final AdminSessionUser cairoAdmin = user(6, 6);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private MailService mail;
    private NdcMessagingClient messaging;
    private AgencyService agencies;
    private AgencyApprovalService approvals;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).userAlias("user" + id).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_USER (USER_ID INT PRIMARY KEY, USER_ALIAS VARCHAR(100) NOT NULL UNIQUE, FIRST_NAME VARCHAR(100),
                            EMAIL VARCHAR(100), USER_STATUS INT, DISABLE_SIGNIN INT, LAST_MOD_TIME DATETIME,
                            LAST_MODIFIED_PASS_TIME DATETIME)""",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                """
                        CREATE TABLE TT_USER_GROUP (GROUP_ID INT PRIMARY KEY, GROUP_NAME VARCHAR(100), PARENT_GROUP INT,
                            GROUP_LEVEL INT, STATUS INT)""",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, STATUS INT,
                            APPROVAL_STATUS INT, LAST_MOD_TIME DATETIME, APPROVAL_REMARKS VARCHAR(225), APPROVAL_BY INT,
                            APPROVAL_DATE DATETIME, TRANSACTION_ID BIGINT, POS_OBJECT_ID VARCHAR(50))""",
                """
                        CREATE TABLE TT_ORG_CONTACTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, EMAIL VARCHAR(50), PHONE VARCHAR(50),
                            IS_AGENCY_OWNER TINYINT)""",
                "CREATE TABLE TT_TS_PRODUCTS (CONTENT_ID INT, PRODUCT_NAME VARCHAR(125))",
                "CREATE TABLE TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ATTRIBUTE_ID INT, ATTRIBUTE_NAME VARCHAR(50), CATEGORY_ID INT)",
                "CREATE TABLE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID INT, CATEGORY_ATTRIBUTE_ID INT)",
                """
                        CREATE TABLE TT_AGENCY_ASSIGNED_ATTRIBUTES (ID INT AUTO_INCREMENT PRIMARY KEY, ATTRIBUTE_ASSIGNMENT_ID INT,
                            AGENCY_ID INT, CATEGORY_ATTRIBUTE_ID INT, CREATED_BY INT, UNIQUE (AGENCY_ID, CATEGORY_ATTRIBUTE_ID))""",
                """
                        CREATE TABLE NDC_AUDIT_LOG (AUDIT_ID INT AUTO_INCREMENT PRIMARY KEY, MODULE INT, ACTION_TYPE INT, USER_ID INT,
                            CHANGES VARCHAR(4000), ACTION_MESSAGE VARCHAR(500))""",
                """
                        CREATE TABLE AUDIT_LOG (ID BIGINT AUTO_INCREMENT PRIMARY KEY, USER_ID INT, DESCRIPTION VARCHAR(255),
                            AUDIT_OPERATION VARCHAR(255), CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, AUDIT_ACTION INT)""",
                """
                        INSERT INTO TT_USER_GROUP VALUES (101, 'Cairo', 0, 2, 0), (102, 'Giza', 0, 2, 0), (201, 'Zeta', 101, 3, 0),
                            (202, 'Beta', 102, 3, 0), (203, 'Alpha & Co', 101, 3, 0)""",
                """
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, ORGANIZATION_TYPE, STATUS, APPROVAL_STATUS, LAST_MOD_TIME)
                        VALUES ('BR1', 101, 2, 1, 1, '2026-01-01'), ('AGN1', 201, 3, 1, 1, '2026-01-03'),
                            ('AGN2', 202, 3, 1, 1, '2026-01-01'), ('AGN3', 203, 3, 0, 0, '2026-01-02')""",
                """
                        INSERT INTO TT_USER VALUES (6, 'user6', 'Cairo Admin', 'c@x.com', 1, 1, NULL, NULL),
                            (30, 'AGN1:owner@x.com', 'Zed', 'owner@x.com', 1, 1, NULL, NULL),
                            (31, 'AGN3:owner@x.com', 'Mona <b>', 'owner@x.com', 0, 0, NULL, NULL),
                            (32, 'AGN3:second@x.com', 'Second', 'second@x.com', 1, 1, NULL, NULL),
                            (33, 'AGN2:owner@x.com', 'Beta Owner', 'owner@x.com', 1, 1, NULL, NULL)""",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (101, 6), (201, 30), (203, 31), (203, 32), (202, 33)",
                """
                        INSERT INTO TT_ORG_CONTACTS VALUES ('BR1', 2, 'late@x.com', '2', 0), ('BR1', 1, 'branch@x.com', '19000', 0),
                            ('AGN3', 1, 'second@x.com', '1', 0), ('AGN3', 2, 'owner@x.com', '1', 1)""",
                "INSERT INTO TT_TS_PRODUCTS VALUES (3, 'Others'), (2, 'Hotel'), (1, 'Flight')",
                "INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES VALUES (1, 'A', 1), (3, 'C', 1), (9, 'Other', 2)",
                "INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS VALUES (11, 1), (13, 3)")
                .forEach(sql -> jdbc.sql(sql).update());
        messaging = mock(NdcMessagingClient.class);
        mail = spy(new MailService(messaging, null));
        AgencyRepository repository = new AgencyRepository(jdbc);
        AgencyApprovalRepository approvalRepository = new AgencyApprovalRepository(jdbc);
        agencies = new AgencyService(repository);
        approvals = new AgencyApprovalService(repository, approvalRepository,
                new AuditLog(jdbc, JsonMapper.builder().build()),
                new AgencyMailer(mail, new AdminProperties("https://admin.example",
                        new AdminProperties.Mail("from@x.com", "19359", "info@x.com"), null, null), approvalRepository),
                new TransactionTemplate(new DataSourceTransactionManager(database)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private List<String> codes(AdminSessionUser user, List<Integer> branches, Boolean includeInactive, String sorted,
                               String search) {
        return agencies.ofBranches(user, new AgenciesOfBranchesRequest(branches, includeInactive), sorted, search).stream()
                .map(AgencyOption::code).toList();
    }

    private Map<String, Object> row(String table, String column, Object value) {
        return jdbc.sql("SELECT * FROM " + table + " WHERE " + column + " = ?").param(value).query().singleRow();
    }

    private List<Map<String, Object>> rows(String table) {
        return jdbc.sql("SELECT * FROM " + table).query().listOfRows();
    }

    @Test
    void listsTheAgenciesOfBranches() {
        assertThat(agencies.ofBranches(superAdmin, new AgenciesOfBranchesRequest(List.of(101), null), null, null))
                .containsExactly(new AgencyOption(201, "Zeta", "AGN1"));
        assertThat(codes(superAdmin, null, false, null, null)).containsExactly("AGN1", "AGN2");
        assertThat(codes(superAdmin, List.of(), false, "SortByName", null)).containsExactly("AGN2", "AGN1");
        assertThat(codes(superAdmin, List.of(-11, 101), true, "SortByName", null)).containsExactly("AGN3", "AGN2", "AGN1");
        assertThat(codes(superAdmin, List.of(), true, null, null)).containsExactly("AGN1", "AGN3", "AGN2");
        assertThat(codes(superAdmin, List.of(), true, null, "flightSearch")).containsExactly("AGN2", "AGN1");
    }

    @Test
    void branchUsersGetOnlyTheirAgencies() {
        assertThat(codes(cairoAdmin, List.of(-11), true, null, null)).containsExactly("AGN1", "AGN3");
        assertThat(codes(cairoAdmin, List.of(102), true, null, null)).isEmpty();
        assertThat(agencies.active(cairoAdmin)).containsExactly(new AgencyNameAndCode("Zeta", "AGN1"));
        assertThat(agencies.active(superAdmin)).hasSize(2);
        assertThat(agencies.staff(cairoAdmin, null)).extracting(AgencyStaffOption::userStaffId).containsExactly(31, 32, 30);
        assertThat(agencies.staff(cairoAdmin, List.of(202))).isEmpty();
        assertThat(agencies.staff(superAdmin, List.of(202, 201)))
                .containsExactly(new AgencyStaffOption(33, "Beta Owner"), new AgencyStaffOption(30, "Zed"));
    }

    @Test
    void knowsTheNamesOfABranch() {
        assertThat(agencies.nameExists(101, "Zeta", null)).isTrue();
        assertThat(agencies.nameExists(102, "Zeta", null)).isFalse();
        assertThat(agencies.nameExists(101, "Zeta", 201)).isFalse();
        assertThat(agencies.nameExists(101, "Zeta", 203)).isTrue();
        assertThat(agencies.nameExists(0, "Cairo", null)).isFalse();
        assertThat(agencies.products()).containsExactly(new IdName(1, "Flight"), new IdName(3, "Others"));
    }

    @Test
    void approves() {
        assertThat(approvals.approveOrReject(cairoAdmin, new AgencyApprovalRequest("AGN3", 1, " fine ")))
                .isEqualTo(new AgencyApprovalResult("Agency Approved Successfully!!", true));
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN3")).containsEntry("STATUS", 1)
                .containsEntry("APPROVAL_STATUS", 1).containsEntry("APPROVAL_REMARKS", "fine").containsEntry("APPROVAL_BY", 6)
                .containsEntry("POS_OBJECT_ID", "AGN3");
        assertThat(row("TT_USER", "USER_ID", 31)).containsEntry("USER_STATUS", 1).containsEntry("DISABLE_SIGNIN", 1);
        assertThat(row("TT_AGENCY_ASSIGNED_ATTRIBUTES", "AGENCY_ID", 203)).containsEntry("CATEGORY_ATTRIBUTE_ID", 3)
                .containsEntry("ATTRIBUTE_ASSIGNMENT_ID", 13).containsEntry("CREATED_BY", 6);
        assertThat(rows("NDC_AUDIT_LOG")).singleElement().satisfies(row -> assertThat(row).containsEntry("MODULE", 16)
                .containsEntry("ACTION_TYPE", 5).containsEntry("CHANGES", "{\"Approve\":1}")
                .containsEntry("ACTION_MESSAGE", "User user6 approved Agency ID: 203 with name Alpha & Co"));
        assertThat(rows("AUDIT_LOG")).singleElement().satisfies(row -> assertThat(row).containsEntry("AUDIT_ACTION", 6)
                .containsEntry("AUDIT_OPERATION", "ApprovalStatus")
                .containsEntry("DESCRIPTION", "user6 approve AGENCY : ID 203 with Name Alpha & Co"));
        verify(mail).sendHtml(eq("User Credentials Activation"), contains("Dear Mona &lt;b&gt;,"), eq(List.of("owner@x.com")));
    }

    @Test
    void rejects() {
        assertThat(approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 2, null)).statusMessage())
                .isEqualTo("Agency Rejected Successfully!!");
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN3")).containsEntry("STATUS", 0)
                .containsEntry("APPROVAL_STATUS", 2).containsEntry("APPROVAL_REMARKS", "");
        assertThat(row("TT_USER", "USER_ID", 31)).containsEntry("USER_STATUS", 0).containsEntry("DISABLE_SIGNIN", 0);
        assertThat(rows("TT_AGENCY_ASSIGNED_ATTRIBUTES")).isEmpty();
        assertThat(rows("AUDIT_LOG")).singleElement().extracting(row -> row.get("AUDIT_ACTION")).isEqualTo(7);
        ArgumentCaptor<String> body = ArgumentCaptor.captor();
        verify(mail).sendHtml(eq("Agency Alpha & Co Rejected from Wonder Travel Portal"), body.capture(),
                eq(List.of("owner@x.com")), eq(List.of("info@x.com")));
        assertThat(body.getValue()).contains("Agency Name:Alpha &amp; Co", "Mona &lt;b&gt;", "19000", "branch@x.com",
                "https://admin.example/static/images/dashboard_logo.jpg").doesNotContain("xxx", "xximage");
    }

    @Test
    void neverTouchesAnotherContactWhenTheOwnerHasNoLogin() {
        jdbc.sql("DELETE FROM TT_USER WHERE USER_ID = 31").update();
        approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 2, null));
        assertThat(row("TT_USER", "USER_ID", 32)).containsEntry("USER_STATUS", 1).containsEntry("DISABLE_SIGNIN", 1);
        verifyNoInteractions(messaging);
    }

    @Test
    void anotherClassificationStays() {
        jdbc.sql("INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES (ATTRIBUTE_ASSIGNMENT_ID, AGENCY_ID, CATEGORY_ATTRIBUTE_ID)"
                + " VALUES (11, 203, 1)").update();
        approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 1, null));
        assertThat(rows("TT_AGENCY_ASSIGNED_ATTRIBUTES")).singleElement()
                .extracting(row -> row.get("CATEGORY_ATTRIBUTE_ID")).isEqualTo(1);
    }

    @Test
    void refusesUnknownAgenciesAndChangesNothingOnAFailure() {
        for (String code : List.of("AGN2", "BR1", "nope")) {
            assertThatThrownBy(() -> approvals.approveOrReject(cairoAdmin, new AgencyApprovalRequest(code, 1, null)))
                    .isInstanceOf(NotFoundException.class);
        }
        assertThatThrownBy(() -> approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 1, "x".repeat(226))))
                .isInstanceOf(BadRequestException.class);
        jdbc.sql("DROP TABLE AUDIT_LOG").update();
        assertThatThrownBy(() -> approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 1, null)))
                .isInstanceOf(RuntimeException.class);
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN3")).containsEntry("APPROVAL_STATUS", 0);
        assertThat(row("TT_USER", "USER_ID", 31)).containsEntry("USER_STATUS", 0);
        assertThat(rows("NDC_AUDIT_LOG")).isEmpty();
        verifyNoInteractions(messaging);
    }

    @Test
    void anAgencyWithoutOwnerLoginOrAMailThatFailsStillCounts() {
        assertThat(approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN1", 2, null)).success()).isTrue();
        verifyNoInteractions(messaging);
        when(messaging.sendMail(any())).thenThrow(new IllegalStateException("down"));
        assertThat(approvals.approveOrReject(superAdmin, new AgencyApprovalRequest("AGN3", 2, null)).success()).isTrue();
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN3")).containsEntry("APPROVAL_STATUS", 2);
    }
}
