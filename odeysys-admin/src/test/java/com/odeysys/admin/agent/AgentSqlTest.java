package com.odeysys.admin.agent;

import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.agency.service.AgencyService;
import com.odeysys.admin.agent.dto.AgentContact;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.agent.repository.AgentRepository;
import com.odeysys.admin.agent.repository.AgentRepository.AgentFilter;
import com.odeysys.admin.agent.service.AgentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

/** The agent and agency rules and their SQL, run for real against an in-memory copy of the tables. */
class AgentSqlTest {

    private static final int ALPHA = 201;
    private static final int BETA = 202;
    private static final int OWNER = 30;
    private static final int ADMIN = 31;
    private static final int AGENT = 32;
    private static final int BETA_OWNER = 33;

    private final AdminSessionUser superAdmin = user(1, 1);
    private final AdminSessionUser companyStaff = user(2, 2);
    private final AdminSessionUser cairoAdmin = user(6, 6);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private AgentService agents;
    private AgencyService agencies;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).userAlias("user" + id).build();
    }

    private static AgentFilter of(int agency) {
        return new AgentFilter(agency, null, null, null);
    }

    private static AgencySearchRequest agency(String name, String code, List<Integer> branches, int status) {
        return new AgencySearchRequest(name, code, null, null, null, branches, status);
    }

    private static AgentContact contact(String email, String phone) {
        return new AgentContact(null, "ignored", phone, email, null);
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_USER (USER_ID INT PRIMARY KEY, USER_ALIAS VARCHAR(100) NOT NULL UNIQUE, FIRST_NAME VARCHAR(100),
                            MOBILE_NUMBER VARCHAR(50), EMAIL VARCHAR(100), USER_TYPE INT, USER_STATUS INT, DISABLE_SIGNIN INT,
                            LAST_MOD_TIME DATETIME)""",
                """
                        CREATE TABLE TT_TS_AGENT_STAFF (USER_ID INT PRIMARY KEY, ORGANIZATION_ID INT, CREDIT_LIMIT VARCHAR(20),
                            POSITION VARCHAR(45), ADDRESS VARCHAR(145), JOINING_DATE DATETIME, STATUS TINYINT,
                            PRIMARY_EMAIL VARCHAR(45), PRIMARY_PHONE VARCHAR(50), PRIMARY_PHONE_CODE VARCHAR(10))""",
                "CREATE TABLE TT_TS_AGENT_CREDIT_LIMIT_SETTINGS (AGENT_ID INT, SEQUENCE VARCHAR(45), AMOUNT BIGINT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT PRIMARY KEY, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, STATUS INT,
                            APPROVAL_STATUS INT, COUNTRY_ID INT, STATE_ID INT, CITY_ID INT, LAST_MOD_TIME DATETIME)""",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT, COUNTRY_NAME VARCHAR(50))",
                "CREATE TABLE TT_CITY (CITY_ID INT, CITY_NAME VARCHAR(50))",
                "CREATE TABLE TT_ORG_CONTACTS (ORGANIZATION_ID VARCHAR(50), EMAIL VARCHAR(50), PHONE VARCHAR(50), IS_AGENCY_OWNER TINYINT)",
                """
                        CREATE TABLE NDC_AUDIT_LOG (AUDIT_ID INT AUTO_INCREMENT PRIMARY KEY, MODULE INT, ACTION_TYPE INT, USER_ID INT,
                            CHANGES VARCHAR(4000), ACTION_MESSAGE VARCHAR(500))""",
                "INSERT INTO TT_COUNTRY VALUES (20, 'Egypt')",
                "INSERT INTO TT_CITY VALUES (40, 'Cairo City')",
                """
                        INSERT INTO TT_USER_GROUP VALUES (101, 'Cairo', 0), (102, 'Giza', 0), (201, 'Alpha', 101),
                            (202, 'Beta', 102), (203, 'Zeta', 101)""",
                """
                        INSERT INTO TT_ORGANIZATION VALUES ('BR1', 101, 2, 1, 1, 20, 1, 40, '2026-01-01'),
                            ('AGN1', 201, 3, 1, 1, 20, 1, 40, '2026-01-01'), ('AGN2', 202, 3, 1, 1, 20, 2, 99, '2026-01-03'),
                            ('AGN3', 203, 3, 0, 2, 20, 1, 40, '2026-01-02')""",
                """
                        INSERT INTO TT_USER VALUES (6, 'user6', 'Cairo Admin', '-', 'c@x.com', 6, 1, 1, NULL),
                            (30, 'AGN1:owner@x.com', 'Owner', '+20-1000000001', 'owner@x.com', 3, 0, 0, NULL),
                            (31, 'AGN1:admin@x.com', 'Admin', '+20-1000000002', 'admin@x.com', 3, 1, 1, NULL),
                            (32, 'AGN1:agent@x.com', 'Agent 100%', '1000000003', 'agent@x.com', 3, 1, 1, NULL),
                            (33, 'AGN2:owner@x.com', 'Beta Owner', NULL, 'owner@x.com', 3, 1, 1, NULL)""",
                """
                        INSERT INTO TT_TS_AGENT_STAFF VALUES
                            (31, 201, '1', '0', 'Street', '2025-03-04 10:00:00', 1, 'admin@x.com', '1000000002', '+20'),
                            (32, 201, '40', '1', NULL, NULL, 0, 'agent@x.com', '1000000003', NULL)""",
                "INSERT INTO TT_TS_AGENT_CREDIT_LIMIT_SETTINGS VALUES (31, '1', 9), (31, '0', 5000)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (101, 6), (201, 6), (201, 30), (201, 31), (201, 32), (202, 33)",
                "INSERT INTO TT_ORG_CONTACTS VALUES ('AGN1', 'owner@x.com', 'old', 1), ('AGN1', 'other@x.com', 'old', 0)")
                .forEach(sql -> jdbc.sql(sql).update());
        agents = new AgentService(new AgentRepository(jdbc), new AuditLog(jdbc, JsonMapper.builder().build()),
                new TransactionTemplate(new DataSourceTransactionManager(database)));
        agencies = new AgencyService(new AgencyRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private List<Integer> found(AdminSessionUser user, AgentFilter filter) {
        return agents.search(user, filter, null, null).payload().stream().map(AgentRow::agentId).toList();
    }

    private Map<String, Object> row(String table, int userId) {
        return jdbc.sql("SELECT * FROM " + table + " WHERE USER_ID = ?").param(userId).query().singleRow();
    }

    private List<Map<String, Object>> audit() {
        return jdbc.sql("SELECT MODULE, ACTION_TYPE, USER_ID, CHANGES, ACTION_MESSAGE FROM NDC_AUDIT_LOG").query().listOfRows();
    }

    @Test
    void listsTheAgentsOfAnAgency() {
        assertThat(agents.search(superAdmin, of(ALPHA), null, null).payload()).containsExactly(
                new AgentRow(OWNER, "Owner", "+20-1000000001", "owner@x.com", null, "Agency Owner", 0, 2, 0, "", null),
                new AgentRow(ADMIN, "Admin", "+20-1000000002", "admin@x.com", "2025-03-04", "Admin", 1, 1, 5000, "", "Street"),
                new AgentRow(AGENT, "Agent 100%", "1000000003", "agent@x.com", null, "Agent", 0, 2, 0, "", null));
        assertThat(agents.search(superAdmin, of(ALPHA), 2, 2).payload()).extracting(AgentRow::agentId).containsExactly(AGENT);
        assertThat(agents.search(superAdmin, of(ALPHA), 2, 2).total()).isEqualTo(3);
        assertThat(found(superAdmin, of(0))).isEmpty();
        assertThat(found(superAdmin, of(101))).isEmpty();
    }

    @Test
    void filtersTheAgents() {
        assertThat(found(superAdmin, new AgentFilter(ALPHA, "0%", null, null))).containsExactly(AGENT);
        assertThat(found(superAdmin, new AgentFilter(ALPHA, "x' OR '1'='1", null, null))).isEmpty();
        assertThat(found(superAdmin, new AgentFilter(ALPHA, null, "+20-1000000002", null))).containsExactly(ADMIN);
        assertThat(found(superAdmin, new AgentFilter(ALPHA, null, "100000000", "owner@x.com"))).containsExactly(OWNER);
    }

    @Test
    void branchUsersReachOnlyTheirAgencies() {
        assertThat(found(cairoAdmin, of(ALPHA))).hasSize(3);
        assertThat(found(cairoAdmin, of(BETA))).isEmpty();
        assertThat(found(companyStaff, of(BETA))).containsExactly(BETA_OWNER);
        assertThat(agents.get(cairoAdmin, AGENT).email()).isEqualTo("agent@x.com");
        assertThatThrownBy(() -> agents.get(cairoAdmin, BETA_OWNER)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> agents.changeStatus(cairoAdmin, BETA_OWNER, 0)).isInstanceOf(NotFoundException.class);
        // a user who is not an agent
        assertThatThrownBy(() -> agents.get(superAdmin, 6)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> agents.changeStatus(superAdmin, 6, 0)).isInstanceOf(NotFoundException.class);
        assertThat(audit()).isEmpty();
    }

    @Test
    void readsTheContact() {
        assertThat(agents.get(superAdmin, ADMIN))
                .isEqualTo(new AgentContact(ADMIN, "Admin", "+20-1000000002", "admin@x.com", "+20"));
        assertThat(agents.get(superAdmin, AGENT).phoneCode()).isEmpty();
        assertThat(agents.get(superAdmin, BETA_OWNER).mobileNo()).isNull();
    }

    @Test
    void changesTheStatusOfStaffAndOwners() {
        agents.changeStatus(cairoAdmin, ADMIN, 0);
        assertThat(row("TT_TS_AGENT_STAFF", ADMIN)).containsEntry("STATUS", 0);
        assertThat(row("TT_USER", ADMIN)).containsEntry("USER_STATUS", 0).containsEntry("DISABLE_SIGNIN", 1);
        agents.changeStatus(superAdmin, OWNER, 1);
        // still waiting for the approval of the agency
        assertThat(row("TT_USER", OWNER)).containsEntry("USER_STATUS", 1).containsEntry("DISABLE_SIGNIN", 0);
        assertThat(audit()).containsExactly(
                Map.of("MODULE", 18, "ACTION_TYPE", 4, "USER_ID", 6, "CHANGES", "{\"Deactivate\":0}",
                        "ACTION_MESSAGE", "User user6 deactivated AgentInformation ID: 31 with name Admin"),
                Map.of("MODULE", 18, "ACTION_TYPE", 3, "USER_ID", 1, "CHANGES", "{\"Activate\":1}",
                        "ACTION_MESSAGE", "User user1 activated AgentInformation ID: 30 with name Owner"));
    }

    @Test
    void changesAnAgentAndLeavesTheOwnerContactAlone() {
        agents.update(superAdmin, ADMIN, contact("new@x.com", "+20-1000000009"));
        assertThat(row("TT_USER", ADMIN)).containsEntry("USER_ALIAS", "AGN1:new@x.com").containsEntry("EMAIL", "new@x.com")
                .containsEntry("MOBILE_NUMBER", "+20-1000000009").containsEntry("FIRST_NAME", "Admin");
        assertThat(row("TT_TS_AGENT_STAFF", ADMIN)).containsEntry("PRIMARY_EMAIL", "new@x.com")
                .containsEntry("PRIMARY_PHONE_CODE", "+20").containsEntry("PRIMARY_PHONE", "1000000009");
        assertThat(ownerContacts()).containsExactlyInAnyOrder("owner@x.com", "other@x.com");
        assertThat(audit()).singleElement().extracting(row -> row.get("CHANGES")).isEqualTo("{\"current\":{\"email\":"
                + "\"new@x.com\",\"phone\":\"+20-1000000009\"},\"old\":{\"email\":\"admin@x.com\",\"phone\":\"+20-1000000002\"}}");
    }

    @Test
    void changesTheOwnerWithTheContactOfTheAgency() {
        agents.update(superAdmin, OWNER, contact("boss@x.com", "+20-1000000009"));
        assertThat(row("TT_USER", OWNER)).containsEntry("USER_ALIAS", "AGN1:boss@x.com");
        assertThat(ownerContacts()).containsExactlyInAnyOrder("boss@x.com", "other@x.com");
    }

    private List<String> ownerContacts() {
        return jdbc.sql("SELECT EMAIL FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = 'AGN1'").query(String.class).list();
    }

    @Test
    void refusesWrongChanges() {
        assertThatThrownBy(() -> agents.update(cairoAdmin, ADMIN, contact("new@x.com", "+20-1000000009")))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> agents.update(superAdmin, ADMIN, contact("owner@x.com", "+20-1000000009")))
                .isInstanceOf(ConflictException.class).hasMessage("Email already exists");
        assertThatThrownBy(() -> agents.update(superAdmin, ADMIN, contact("a-very-long-address-of-someone@a-very-long-host.com",
                "+20-1000000009"))).isInstanceOf(BadRequestException.class);
        for (AgentContact wrong : List.of(contact("nomail", "+20-1000000009"), contact(null, "+20-1000000009"),
                contact("new@x.com", null), contact("new@x.com", "1000000009"), contact("new@x.com", "null-1000000009"))) {
            assertThatThrownBy(() -> agents.update(superAdmin, ADMIN, wrong)).isInstanceOf(BadRequestException.class)
                    .hasMessage("Invalid input data");
        }
        assertThat(row("TT_USER", ADMIN)).containsEntry("EMAIL", "admin@x.com");
        assertThat(audit()).isEmpty();
        // keeping the own address is not a conflict
        agents.update(superAdmin, ADMIN, contact("admin@x.com", "+20-1000000009"));
    }

    @Test
    void searchesAgencies() {
        assertThat(agencies.search(superAdmin, agency("lph", null, null, 1), null, null, null).payload()).containsExactly(
                new AgencyRow(ALPHA, "Alpha", "AGN1", "Egypt", "Cairo City", "Cairo", 1, 1));
        assertThat(codes(superAdmin, agency(null, null, null, -1), null)).containsExactly("AGN2", "AGN3", "AGN1");
        assertThat(codes(superAdmin, agency(null, null, List.of(), -1), "SortByName")).containsExactly("AGN1", "AGN2", "AGN3");
        assertThat(codes(superAdmin, agency(null, "AGN2", List.of(102), 1), null)).containsExactly("AGN2");
        assertThat(codes(superAdmin, new AgencySearchRequest(null, null, List.of(20), List.of(1), List.of(40), null, 1), null))
                .containsExactly("AGN1");
        assertThat(agencies.search(superAdmin, agency(null, null, null, -1), 2, 2, null).payload()).hasSize(1);
        assertThat(agencies.search(superAdmin, agency(null, null, null, -1), 2, 2, null).total()).isEqualTo(3);
    }

    @Test
    void branchUsersSearchOnlyTheirAgencies() {
        assertThat(codes(cairoAdmin, agency(null, null, null, -1), null)).containsExactly("AGN3", "AGN1");
        assertThat(codes(cairoAdmin, agency(null, null, List.of(102), -1), null)).isEmpty();
        assertThat(codes(user(4, 4), agency(null, null, null, -1), null)).isEmpty();
        assertThat(codes(companyStaff, agency(null, null, null, -1), null)).hasSize(3);
    }

    private List<String> codes(AdminSessionUser user, AgencySearchRequest request, String sorted) {
        return agencies.search(user, request, null, null, sorted).payload().stream().map(AgencyRow::code).toList();
    }
}
