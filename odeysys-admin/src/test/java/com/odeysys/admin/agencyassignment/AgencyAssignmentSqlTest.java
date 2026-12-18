package com.odeysys.admin.agencyassignment;

import com.odeysys.admin.agencyassignment.dto.AssignmentDetails;
import com.odeysys.admin.agencyassignment.dto.AssignmentRequest;
import com.odeysys.admin.agencyassignment.dto.AssignmentRow;
import com.odeysys.admin.agencyassignment.repository.AgencyAssignmentRepository;
import com.odeysys.admin.agencyassignment.service.AgencyAssignmentService;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The assignments and their SQL, run for real against an in-memory copy of the tables. Category 1 (Classification) has a
 * single choice: agencies 101 and 102 have C, 103 has A. Category 2 takes several; nobody has an attribute of it.
 */
class AgencyAssignmentSqlTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(6).userType(6).build();
    private static final int A = 1;
    private static final int B = 2;
    private static final int C = 3;
    private static final int C_ASSIGNMENT = 30;
    private static final int A_ASSIGNMENT = 10;
    private static final int ALL = -11;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private AgencyAssignmentService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("CREATE TABLE TT_ORG_CATEGORIES (CATEGORY_ID INT PRIMARY KEY, CATEGORY_NAME VARCHAR(99), STATUS BIT, IS_MULTI_SELECT BIT)",
                """
                        CREATE TABLE TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ATTRIBUTE_ID INT PRIMARY KEY, ATTRIBUTE_NAME VARCHAR(99),
                            STATUS BIT, CATEGORY_ID INT)""",
                """
                        CREATE TABLE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID INT AUTO_INCREMENT(100) PRIMARY KEY,
                            CATEGORY_ATTRIBUTE_ID INT UNIQUE, STATUS TINYINT, CREATION_TIME DATETIME, CREATED_BY INT,
                            LAST_MOD_TIME TIMESTAMP, LAST_MODIFIED_BY INT)""",
                """
                        CREATE TABLE TT_AGENCY_ASSIGNED_ATTRIBUTES (ID INT AUTO_INCREMENT PRIMARY KEY, ATTRIBUTE_ASSIGNMENT_ID INT,
                            AGENCY_ID INT, CATEGORY_ATTRIBUTE_ID INT, CREATION_TIME DATETIME, CREATED_BY INT,
                            UNIQUE (AGENCY_ID, CATEGORY_ATTRIBUTE_ID),
                            FOREIGN KEY (ATTRIBUTE_ASSIGNMENT_ID) REFERENCES TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID))""",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT PRIMARY KEY, GROUP_NAME VARCHAR(99), PARENT_GROUP INT)",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(9), GROUP_ID INT, ORGANIZATION_TYPE INT, STATUS INT,
                            APPROVAL_STATUS INT, COUNTRY_ID INT)""",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT, COUNTRY_NAME VARCHAR(99))",
                "INSERT INTO TT_ORG_CATEGORIES VALUES (1, 'Classification', TRUE, FALSE), (2, 'Product', TRUE, TRUE), (3, 'Bare', TRUE, TRUE),"
                        + " (4, 'Off', FALSE, FALSE)",
                "INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES VALUES (1, 'A', TRUE, 1), (2, 'B', TRUE, 1), (3, 'C', TRUE, 1),"
                        + " (4, 'D', FALSE, 1), (5, 'Hotel', TRUE, 2), (6, 'Car', NULL, 2), (7, 'X', TRUE, 4)",
                "INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS VALUES (10, 1, 0, NOW(), 1, NOW(), 1), (30, 3, 1, NOW(), 1, NOW(), 1)",
                "INSERT INTO TT_USER_GROUP VALUES (11, 'Cairo', 1), (12, 'Dubai', 1), (101, 'Zed', 11), (102, 'Amal', 11),"
                        + " (103, 'Nile', 12), (104, 'Free', 12), (105, 'Closed', 12), (106, 'Waiting', 12)",
                "INSERT INTO TT_ORGANIZATION VALUES ('B11', 11, 2, 1, 1, 20), ('B12', 12, 2, 1, 1, 21), ('A101', 101, 3, 1, 1, 20),"
                        + " ('A102', 102, 3, 1, 1, 20), ('A103', 103, 3, 1, 1, 21), ('A104', 104, 3, 1, 1, 21),"
                        + " ('A105', 105, 3, 0, 1, 21), ('A106', 106, 3, 1, 0, 21)",
                "INSERT INTO TT_COUNTRY VALUES (20, 'Egypt'), (21, 'UAE')",
                "INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES (ATTRIBUTE_ASSIGNMENT_ID, AGENCY_ID, CATEGORY_ATTRIBUTE_ID) VALUES"
                        + " (30, 101, 3), (30, 102, 3), (10, 103, 1)")
                .forEach(sql -> jdbc.sql(sql).update());
        service = new AgencyAssignmentService(new AgencyAssignmentRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static AssignmentRequest request(int category, int attribute, List<Integer> branches, Integer... agencies) {
        return new AssignmentRequest(null, branches, List.of(agencies), category, attribute);
    }

    private List<Integer> agenciesOf(int attribute) {
        return jdbc.sql("SELECT AGENCY_ID FROM TT_AGENCY_ASSIGNED_ATTRIBUTES WHERE CATEGORY_ATTRIBUTE_ID = ? ORDER BY AGENCY_ID")
                .param(attribute).query(Integer.class).list();
    }

    private Map<String, Object> stored(int id) {
        return jdbc.sql("SELECT * FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS WHERE ATTRIBUTE_ASSIGNMENT_ID = ?").param(id).query().singleRow();
    }

    @Test
    void searches() {
        AssignmentRow a = new AssignmentRow(A_ASSIGNMENT, 0, "Classification", "A");
        AssignmentRow c = new AssignmentRow(C_ASSIGNMENT, 1, "Classification", "C");
        assertThat(service.search(null, null, 1, 1, 10).payload()).containsExactly(c);
        assertThat(service.search(List.of(), List.of(), -1, 1, 10).payload()).containsExactly(a, c);
        assertThat(service.search(List.of(1, 2), List.of(A, B), -1, 1, 10).payload()).containsExactly(a);
        assertThat(service.search(List.of(2), null, -1, 1, 10).payload()).isEmpty();
        assertThat(service.search(null, null, -1, 2, 1)).satisfies(page -> {
            assertThat(page.payload()).containsExactly(c);
            assertThat(page.total()).isEqualTo(2);
        });
    }

    @Test
    void findsOne() {
        assertThat(service.get(C_ASSIGNMENT, false)).isEqualTo(new AssignmentDetails(1, C, null, null, null));
        assertThat(service.get(C_ASSIGNMENT, true)).isEqualTo(new AssignmentDetails(1, C,
                List.of(new IdName(102, "Amal"), new IdName(101, "Zed")), List.of(new IdName(11, "Cairo")), List.of(new IdName(20, "Egypt"))));
        assertThatThrownBy(() -> service.get(9, true)).isInstanceOf(BadRequestException.class)
                .hasMessage("No Assignment was found with this id");
    }

    @Test
    void createsForChosenAgencies() {
        int id = service.create(USER, request(1, B, List.of(12), 104));
        assertThat(agenciesOf(B)).containsExactly(104);
        assertThat(stored(id)).containsEntry("CATEGORY_ATTRIBUTE_ID", B).containsEntry("STATUS", 1).containsEntry("CREATED_BY", 6)
                .containsEntry("LAST_MODIFIED_BY", 6);
        assertThat(jdbc.sql("SELECT ATTRIBUTE_ASSIGNMENT_ID FROM TT_AGENCY_ASSIGNED_ATTRIBUTES WHERE AGENCY_ID = 104 AND CREATED_BY = 6")
                .query(Integer.class).single()).isEqualTo(id);
    }

    @Test
    void allAgenciesAreTheActiveOnes() {
        service.create(USER, request(1, B, List.of(11, 12), ALL));
        assertThat(agenciesOf(B)).as("a single choice: only an agency without one").containsExactly(104);
        service.create(USER, request(2, 5, List.of(11, 12), ALL));
        assertThat(agenciesOf(5)).containsExactly(101, 102, 103, 104);
    }

    @Test
    void refusesToCreate() {
        conflict(() -> service.create(USER, request(1, C, List.of(12), 104)), "Attribute is assigned Before.");
        conflict(() -> service.create(USER, request(1, B, List.of(11, 12), 101, 104)),
                "All or some selected agencies already have attribute assigned under same category.");
        conflict(() -> service.create(USER, request(1, B, List.of(11), ALL)),
                "All agencies are already assigned on other attributes under the selected single select category");
        badRequest(() -> service.create(USER, request(3, B, List.of(11), 101)),
                "No attributes are configured for the selected category type [Bare].");
        badRequest(() -> service.create(USER, request(4, 7, List.of(11), 101)), "Category/Attribute Off is inActive");
        badRequest(() -> service.create(USER, request(1, 4, List.of(11), 101)), "Category/Attribute Classification is inActive");
        badRequest(() -> service.create(USER, request(1, 5, List.of(11), 101)), "Attribute with id 5 do not exist");
        badRequest(() -> service.create(USER, request(2, 5, List.of(11), 101, 104)), AssignmentRequest.NO_AGENCY);
        badRequest(() -> service.create(USER, request(2, 5, List.of(11, 1), 101, 11)), AssignmentRequest.NO_AGENCY);
        assertThatThrownBy(() -> service.create(USER, request(9, 5, List.of(11), 101))).isInstanceOf(NotFoundException.class);
        assertThat(agenciesOf(B)).isEmpty();
        assertThat(agenciesOf(5)).isEmpty();
    }

    @Test
    void overwrites() {
        service.overwrite(USER, C_ASSIGNMENT, request(1, C, List.of(11, 12), 101, 104, 104));
        assertThat(agenciesOf(C)).containsExactly(101, 104);
        assertThat(stored(C_ASSIGNMENT)).containsEntry("LAST_MODIFIED_BY", 6).containsEntry("CREATED_BY", 1);

        service.overwrite(USER, C_ASSIGNMENT, request(1, C, List.of(11), ALL));
        assertThat(agenciesOf(C)).containsExactly(101, 102);
        service.overwrite(USER, C_ASSIGNMENT, request(1, C, List.of(11), ALL));
        assertThat(agenciesOf(C)).as("its own agencies do not stand in the way").containsExactly(101, 102);

        conflict(() -> service.overwrite(USER, C_ASSIGNMENT, request(1, C, List.of(12), 103)), null);
        assertThat(agenciesOf(C)).containsExactly(101, 102);
    }

    @Test
    void assignsMore() {
        service.assign(USER, C_ASSIGNMENT, request(1, C, List.of(11, 12), 101, 104));
        assertThat(agenciesOf(C)).containsExactly(101, 102, 104);
        assertThat(stored(C_ASSIGNMENT)).containsEntry("LAST_MODIFIED_BY", 6);
        conflict(() -> service.assign(USER, C_ASSIGNMENT, request(1, C, List.of(11, 12), ALL)), null);
        conflict(() -> service.assign(USER, C_ASSIGNMENT, request(1, C, List.of(12), 103)), null);

        int hotel = service.create(USER, request(2, 5, List.of(11), 101));
        service.assign(USER, hotel, request(2, 5, List.of(11, 12), ALL));
        assertThat(agenciesOf(5)).containsExactly(101, 102, 103, 104);
        badRequest(() -> service.assign(USER, 9, request(1, C, List.of(12), 104)), "No Assignment was found with this id");
    }

    @Test
    void usesTheAttributeOfTheAssignmentNotTheOneSent() {
        service.assign(USER, C_ASSIGNMENT, request(2, 5, List.of(12), 104));
        assertThat(agenciesOf(C)).containsExactly(101, 102, 104);
        assertThat(agenciesOf(5)).isEmpty();
        conflict(() -> service.assign(USER, C_ASSIGNMENT, request(2, 5, List.of(12), 103)), null);
    }

    @Test
    void unassigns() {
        service.unassign(USER, C_ASSIGNMENT, request(1, C, List.of(11), 101, 103));
        assertThat(agenciesOf(C)).containsExactly(102);
        assertThat(agenciesOf(A)).containsExactly(103);
        assertThatThrownBy(() -> service.unassign(USER, C_ASSIGNMENT, request(1, C, List.of(11), 102)))
                .isInstanceOf(ConflictException.class).hasMessageStartingWith("Classification ‘C’");
        badRequest(() -> service.unassign(USER, C_ASSIGNMENT, request(1, C, List.of(11), ALL)), AssignmentRequest.NO_AGENCY);
        assertThat(agenciesOf(C)).containsExactly(102);

        service.unassign(USER, A_ASSIGNMENT, request(1, A, List.of(12), 103));
        assertThat(agenciesOf(A)).isEmpty();
        badRequest(() -> service.get(A_ASSIGNMENT, false), null);
    }

    @Test
    void changesTheStatus() {
        service.updateStatus(USER, A_ASSIGNMENT, 1);
        service.updateStatus(USER, A_ASSIGNMENT, 1);
        assertThat(stored(A_ASSIGNMENT)).containsEntry("STATUS", 1).containsEntry("LAST_MODIFIED_BY", 6);
        service.updateStatus(USER, A_ASSIGNMENT, null);
        assertThat(stored(A_ASSIGNMENT)).containsEntry("STATUS", 0);
        jdbc.sql("UPDATE TT_ORG_CATEGORY_ATTRIBUTES SET STATUS = FALSE WHERE CATEGORY_ATTRIBUTE_ID = 1").update();
        conflict(() -> service.updateStatus(USER, A_ASSIGNMENT, null),
                "Cannot activate assignation. The selected category/Attribute is inactive.");
        service.updateStatus(USER, A_ASSIGNMENT, 0);
        badRequest(() -> service.updateStatus(USER, A_ASSIGNMENT, 2), null);
        badRequest(() -> service.updateStatus(USER, 9, 1), "No Assignment was found with this id");
    }

    @Test
    void exports() throws Exception {
        Sheet sheet = sheet(1);
        assertThat(sheet.getSheetName()).isEqualTo("Agency Assignment");
        assertThat(texts(sheet.getRow(0)).getFirst()).isEqualTo("Agency Assignment Report ");
        assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("A1:N1");
        assertThat(texts(sheet.getRow(2))).containsExactly("Category Name", "Attribute Name", "Assignation Status", "Agency Name", "Agency Code");
        assertThat(texts(sheet.getRow(3))).containsExactly("Classification", "A", "IN_ACTIVE", "Nile", "A103");
        assertThat(texts(sheet.getRow(4))).containsExactly("Classification", "C", "ACTIVE", "Amal", "A102");
        assertThat(sheet.getRow(4).getCell(0).getCellStyle().getAlignment()).isEqualTo(HorizontalAlignment.CENTER);
        assertThat(sheet.getLastRowNum()).isEqualTo(6);
        assertThat(sheet(2).getPhysicalNumberOfRows()).isZero();
        badRequest(() -> service.export(List.of(1, 2), null), "You MUST select at most one category");
    }

    private Sheet sheet(int category) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.export(List.of(category), null).writeTo(response, "x.xls");
        return new HSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray())).getSheetAt(0);
    }

    private static List<String> texts(Row row) {
        List<String> texts = new ArrayList<>();
        row.forEach(cell -> texts.add(cell.getStringCellValue()));
        return texts;
    }

    private static void conflict(Runnable call, String message) {
        fails(call, ConflictException.class, message);
    }

    private static void badRequest(Runnable call, String message) {
        fails(call, BadRequestException.class, message);
    }

    private static void fails(Runnable call, Class<? extends Exception> type, String message) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(type, e -> {
            if (message != null) {
                assertThat(e).hasMessage(message);
            }
        });
    }
}
