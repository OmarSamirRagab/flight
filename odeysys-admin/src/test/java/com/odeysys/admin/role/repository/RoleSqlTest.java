package com.odeysys.admin.role.repository;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.role.dto.RoleApprovalRequest;
import com.odeysys.admin.role.dto.RoleCopyRequest;
import com.odeysys.admin.role.dto.RoleCreateRequest;
import com.odeysys.admin.role.dto.RoleDetails;
import com.odeysys.admin.role.dto.RolePermission;
import com.odeysys.admin.role.dto.RoleRow;
import com.odeysys.admin.role.dto.RoleUpdateRequest;
import com.odeysys.admin.role.service.RoleService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The role rules and their SQL, run for real against an in-memory copy of the tables. */
class RoleSqlTest {

    private static final RolePermission VIEW_STAFF = new RolePermission("staff", true, false, false);
    private static final RolePermission EDIT_ROLE = new RolePermission("role", true, true, false);

    private final AdminSessionUser superAdmin = user(9, 1);
    private final AdminSessionUser companyStaff = user(7, 2);
    private final AdminSessionUser branchStaff = user(4, 4);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private RoleService service;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).approvalId(7).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_ROLE (ROLE_ID INT AUTO_INCREMENT PRIMARY KEY, ROLE_NAME VARCHAR(50) NOT NULL,
                            ROLE_TYPE INT DEFAULT 0, STATUS INT DEFAULT 0 NOT NULL, CREATED_BY INT DEFAULT 0 NOT NULL,
                            CREATED_DATE DATETIME, LAST_MODE_TIME DATETIME, LAST_MODE_BY INT, APPROVAL_USER_ID INT,
                            APPROVAL_STATUS INT, APPROVAL_DATE DATETIME, APPROVAL_REMARKS VARCHAR(225),
                            APPROVAL_BY INT DEFAULT 0)""",
                """
                        CREATE TABLE TT_TS_ROLE_MENU_PERMISSIONS (ID INT AUTO_INCREMENT PRIMARY KEY, ROLE_ID INT,
                            MENU_ID INT, PERMISSION_ID INT, LAST_MOD_BY INT, LAST_MOD_TIME DATETIME, UNIQUE (ROLE_ID, MENU_ID))""",
                "CREATE TABLE TT_TS_PERMISSIONS (PERMISSION_ID INT PRIMARY KEY, IS_VIEW TINYINT, IS_APPROVE TINYINT, IS_EDIT TINYINT)",
                "CREATE TABLE TT_TS_MENUS (MENU_ID INT PRIMARY KEY, MENU_DISPLAY_TEXT VARCHAR(100), OLD_LEVEL INT)",
                """
                        CREATE TABLE TT_TS_ROLE_TAB_MENU (ROLE_ID INT, TAB_ID INT, MENU_ID INT, SUBMENU_ID INT, EDIT TINYINT,
                            VIEW TINYINT, APPROVE TINYINT, CREATED_BY INT NOT NULL, LAST_MODE_BY INT, LAST_MODE_TIME DATETIME,
                            CREATED_DATE DATETIME, STATUS INT NOT NULL, PRIMARY KEY (ROLE_ID, TAB_ID, MENU_ID, SUBMENU_ID))""",
                """
                        INSERT INTO TT_TS_PERMISSIONS VALUES (1,0,0,0), (2,0,0,1), (3,0,1,0), (4,0,1,1), (5,1,0,0), (6,1,0,1),
                            (7,1,1,0), (8,1,1,1)""",
                """
                        INSERT INTO TT_TS_MENUS VALUES (2004, 'staff', 2), (2004001, 'staff', 3), (2001002, 'role', 3),
                            (2001004, '', 3), (2001005, '', 3)""")
                .forEach(sql -> jdbc.sql(sql).update());
        service = new RoleService(new RoleRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private Map<String, Object> role(int id) {
        return jdbc.sql("SELECT * FROM TT_TS_ROLE WHERE ROLE_ID = ?").param(id).query().singleRow();
    }

    private List<String> oldRights(int id) {
        return jdbc.sql("""
                        SELECT CONCAT_WS('-', TAB_ID, MENU_ID, SUBMENU_ID, VIEW, EDIT, APPROVE, CREATED_BY) FROM TT_TS_ROLE_TAB_MENU
                        WHERE ROLE_ID = ? ORDER BY TAB_ID, MENU_ID, SUBMENU_ID""")
                .param(id).query(String.class).list();
    }

    private List<String> newRights(int id) {
        return jdbc.sql("""
                        SELECT CONCAT_WS('-', MENU_ID, PERMISSION_ID) FROM TT_TS_ROLE_MENU_PERMISSIONS
                        WHERE ROLE_ID = ? ORDER BY MENU_ID""")
                .param(id).query(String.class).list();
    }

    @Test
    void addWritesBothPermissionTables() {
        service.add(superAdmin, new RoleCreateRequest("Sales", Arrays.asList(VIEW_STAFF, EDIT_ROLE, null,
                new RolePermission("noSuchScreen", true, true, true))));

        assertThat(newRights(1)).containsExactly("2001002-6", "2004001-5");
        assertThat(oldRights(1)).containsExactly("2-1-2-1-1-0-9", "2-4-1-1-0-0-9");
        assertThat(role(1)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_USER_ID", 0).containsEntry("CREATED_BY", 9);
        assertThat(service.get(1)).contains(new RoleDetails("Sales", "", List.of(EDIT_ROLE, VIEW_STAFF)));
        assertThat(service.get(2)).isEmpty();
    }

    @Test
    void theApproverOfTheUserIsStored() {
        service.add(branchStaff, new RoleCreateRequest("Sales", List.of(VIEW_STAFF)));
        assertThat(role(1)).containsEntry("APPROVAL_USER_ID", 7);
    }

    @Test
    void aScreenWithoutRightsIsLeftOutOfTheOldTable() {
        service.add(superAdmin, new RoleCreateRequest("Sales",
                List.of(EDIT_ROLE, new RolePermission("staff", false, null, false))));
        assertThat(newRights(1)).containsExactly("2001002-6", "2004001-1");
        assertThat(oldRights(1)).hasSize(1);
    }

    @Test
    void updateReplacesThePermissionsAndSignsADecision() {
        service.add(superAdmin, new RoleCreateRequest("Sales", List.of(VIEW_STAFF)));

        service.update(branchStaff, 1, new RoleUpdateRequest("Sales Team", "fine", 1, List.of(EDIT_ROLE)));
        assertThat(service.get(1)).contains(new RoleDetails("Sales Team", "fine", List.of(EDIT_ROLE)));
        assertThat(oldRights(1)).containsExactly("2-1-2-1-1-0-0");
        assertThat(role(1)).containsEntry("STATUS", 1).containsEntry("APPROVAL_BY", 4)
                .containsEntry("LAST_MODE_BY", 4).containsEntry("CREATED_BY", 9);

        service.update(superAdmin, 1, new RoleUpdateRequest("Sales Team", "again", 0, List.of(EDIT_ROLE)));
        assertThat(role(1)).containsEntry("STATUS", 0).containsEntry("APPROVAL_BY", 0)
                .containsEntry("APPROVAL_DATE", null);

        service.update(companyStaff, 1, new RoleUpdateRequest("Sales Team", "again", 0, List.of(EDIT_ROLE)));
        assertThat(role(1)).containsEntry("APPROVAL_BY", 7);
    }

    @Test
    void copyTakesEveryPermissionAlsoOfUnnamedScreens() {
        service.add(superAdmin, new RoleCreateRequest("Sales", List.of(VIEW_STAFF)));
        jdbc.sql("INSERT INTO TT_TS_ROLE_MENU_PERMISSIONS (ROLE_ID, MENU_ID, PERMISSION_ID) VALUES (1, 2001004, 8), (1, 2001005, 5)")
                .update();

        service.copy(superAdmin, new RoleCopyRequest(1, "Sales Copy"));

        assertThat(newRights(2)).containsExactly("2001004-8", "2001005-5", "2004001-5");
        assertThat(oldRights(2)).containsExactly("2-1-4-1-1-1-9", "2-1-5-1-0-0-9", "2-4-1-1-0-0-9");
        assertThat(role(2)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0);
    }

    @Test
    void aTakenNameIsRefused() {
        service.add(superAdmin, new RoleCreateRequest("Sales", List.of(VIEW_STAFF)));
        service.add(superAdmin, new RoleCreateRequest("Finance", List.of(VIEW_STAFF)));

        assertThat(service.nameExists("Sales")).isTrue();
        assertThat(service.nameExists("Other")).isFalse();
        assertThat(service.nameExists("")).isFalse();
        assertThatThrownBy(() -> service.add(superAdmin, new RoleCreateRequest("Sales", List.of())))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.copy(superAdmin, new RoleCopyRequest(1, "Finance")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.update(superAdmin, 2, new RoleUpdateRequest("Sales", "", 1, List.of())))
                .isInstanceOf(ConflictException.class);
        assertThat(newRights(2)).hasSize(1);
    }

    @Test
    void approvalAndStatus() {
        service.add(superAdmin, new RoleCreateRequest("Sales", List.of(VIEW_STAFF)));

        service.approveOrReject(branchStaff, 1, new RoleApprovalRequest(" ok ", 1));
        assertThat(role(1)).containsEntry("STATUS", 1).containsEntry("APPROVAL_STATUS", 1)
                .containsEntry("APPROVAL_REMARKS", "ok").containsEntry("APPROVAL_BY", 4);
        service.changeStatus(branchStaff, 1, 0);
        assertThat(role(1)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 1)
                .containsEntry("LAST_MODE_BY", 4);
        service.approveOrReject(superAdmin, 1, new RoleApprovalRequest("no", 2));
        assertThat(role(1)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 2);
        assertThat(newRights(1)).hasSize(1);

        assertThatThrownBy(() -> service.approveOrReject(superAdmin, 1, new RoleApprovalRequest("", 0)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.changeStatus(superAdmin, 1, -1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(superAdmin, 1, new RoleUpdateRequest("Sales", "", 3, List.of())))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void anUnknownRoleIsNotFound() {
        assertThatThrownBy(() -> service.approveOrReject(superAdmin, 5, new RoleApprovalRequest("", 1)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.changeStatus(superAdmin, 5, 1)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.copy(superAdmin, new RoleCopyRequest(5, "Copy")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.update(superAdmin, 5, new RoleUpdateRequest("Sales", "", 1, List.of())))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchFiltersSortsAndPages() {
        List.of("Sales", "Finance", "Sales Team").forEach(name ->
                service.add(branchStaff, new RoleCreateRequest(name, List.of(VIEW_STAFF))));
        service.add(superAdmin, new RoleCreateRequest("Audit", List.of(VIEW_STAFF)));
        service.changeStatus(superAdmin, 2, 1);

        var page = service.search(superAdmin, null, -1, 2, 3);
        assertThat(page.total()).isEqualTo(4);
        assertThat(page.payload()).extracting(RoleRow::name).containsExactly("Sales Team");
        assertThat(service.search(superAdmin, " Sales ", 0, null, null).payload()).extracting(RoleRow::name)
                .containsExactly("Sales", "Sales Team");
        assertThat(service.search(superAdmin, null, 1, 1, 10).payload())
                .containsExactly(new RoleRow(2, "Finance", 1, 0));
        assertThat(service.search(companyStaff, null, -1, 0, 10).total()).isEqualTo(3);
        assertThat(service.search(superAdmin, "%", -1, null, null).payload()).isEmpty();
    }
}
