package com.odeysys.admin.department.repository;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.ContentIdRepository;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.department.dto.DepartmentApprovalRequest;
import com.odeysys.admin.department.dto.DepartmentDetails;
import com.odeysys.admin.department.dto.DepartmentRequest;
import com.odeysys.admin.department.dto.DepartmentRow;
import com.odeysys.admin.department.service.DepartmentService;
import com.odeysys.common.error.exception.ConflictException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The department SQL, run for real against an in-memory copy of the tables. */
class DepartmentSqlTest {

    private final AdminSessionUser superAdmin = AdminSessionUser.builder().userId(9).userType(1).siteId(1).build();

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private DepartmentService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE"
                        + ";NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_DEPARTMENT (CONTENT_ID INT NOT NULL PRIMARY KEY, DEPARTMENT VARCHAR(100) NOT NULL,
                            STATUS INT DEFAULT 0, CREATION_TIME DATETIME NOT NULL, LAST_MOD_TIME DATETIME NOT NULL,
                            CREATED_BY INT DEFAULT 0, LAST_UPDATED_BY INT NOT NULL, SITE_ID INT NOT NULL,
                            APPROVAL_USER_ID INT DEFAULT 0, APPROVAL_STATUS INT DEFAULT 0, APPROVAL_DATE DATETIME,
                            APPROVAL_REMARKS VARCHAR(225), APPROVAL_BY INT DEFAULT 0)""",
                "CREATE TABLE TT_TS_DEPARTMENT_QUEUE_MAPPING (CONTENT_ID INT, QUEUE_ID INT, PRIMARY KEY (CONTENT_ID, QUEUE_ID))",
                "CREATE TABLE TT_TS_STAFF_DEPARTMENT_MAPPING (USER_ID INT, CONTENT_ID INT, PRIMARY KEY (USER_ID, CONTENT_ID))",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(255), INT_CODE INT, VALUE VARCHAR(255), PRIMARY KEY (TYPE_NAME, INT_CODE))",
                "CREATE TABLE TT_SEQUENCES (SEQUENCE_NAME VARCHAR(255) PRIMARY KEY, SEQUENCE_NEXT_HI_VALUE INT)",
                "INSERT INTO TT_ENUM_VALUES VALUES ('QUEUE_STATUS', 1, 'New Booking'), ('QUEUE_STATUS', 3, 'On Hold'), ('STATUS', 5, 'x')",
                "INSERT INTO TT_SEQUENCES VALUES ('CONTENT_ID', 100), ('PAX_UID', 7)")
                .forEach(sql -> jdbc.sql(sql).update());
        service = new DepartmentService(new DepartmentRepository(jdbc), new EnumValueRepository(jdbc),
                new ContentIdRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void add(String name) {
        service.add(superAdmin, new DepartmentRequest(name, List.of(3, 1, 5), null, null));
    }

    private Map<String, Object> row(int id) {
        return jdbc.sql("SELECT * FROM TT_TS_DEPARTMENT WHERE CONTENT_ID = ?").param(id).query().singleRow();
    }

    @Test
    void aDepartmentFromAddToDelete() {
        add("Sales");
        assertThat(service.get(100)).isEqualTo(new DepartmentDetails("Sales", List.of(1, 3), null));
        assertThat(row(100)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_USER_ID", 0).containsEntry("CREATED_BY", 9).containsEntry("SITE_ID", 1);
        assertThat(jdbc.sql("SELECT SEQUENCE_NEXT_HI_VALUE FROM TT_SEQUENCES ORDER BY SEQUENCE_NAME")
                .query(Integer.class).list()).containsExactly(101, 7);

        assertThat(service.approveOrReject(superAdmin, 100, new DepartmentApprovalRequest(1, "ok"))).isTrue();
        assertThat(row(100)).containsEntry("STATUS", 1).containsEntry("APPROVAL_STATUS", 1)
                .containsEntry("APPROVAL_BY", 9).containsEntry("APPROVAL_REMARKS", "ok");

        service.update(superAdmin, 100, new DepartmentRequest("Finance", List.of(3), 2, "no"));
        assertThat(service.get(100)).isEqualTo(new DepartmentDetails("Finance", List.of(3), "no"));
        assertThat(row(100)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 2);

        service.changeStatus(100, 1);
        assertThat(row(100)).containsEntry("STATUS", 1);

        jdbc.sql("INSERT INTO TT_TS_STAFF_DEPARTMENT_MAPPING VALUES (4, 100)").update();
        assertThatThrownBy(() -> service.delete(100)).isInstanceOf(ConflictException.class);
        jdbc.sql("DELETE FROM TT_TS_STAFF_DEPARTMENT_MAPPING").update();
        service.delete(100);
        assertThat(row(100)).containsEntry("STATUS", -1);
        assertThat(service.isDuplicate("Finance", null)).isFalse();
    }

    @Test
    void searchFiltersSortsAndPages() {
        List.of("Sales B", "Sales A", "Sales_C", "Finance").forEach(this::add);
        service.changeStatus(103, 1);

        assertThat(service.search(superAdmin, " Sales ", 0, 1, 2).payload()).extracting(DepartmentRow::departmentName)
                .containsExactly("Sales A", "Sales B");
        var second = service.search(superAdmin, "Sales", 0, 2, 2);
        assertThat(second.payload()).extracting(DepartmentRow::departmentName).containsExactly("Sales_C");
        assertThat(second.total()).isEqualTo(3);

        assertThat(service.search(superAdmin, "s_", -1, null, null).payload())
                .extracting(DepartmentRow::departmentName).containsExactly("Sales_C");
        assertThat(service.search(superAdmin, null, -1, null, null).total()).isEqualTo(4);
        assertThat(service.search(superAdmin, null, 1, null, null).payload())
                .containsExactly(new DepartmentRow("Finance", 103, 1, 0));
    }
}
