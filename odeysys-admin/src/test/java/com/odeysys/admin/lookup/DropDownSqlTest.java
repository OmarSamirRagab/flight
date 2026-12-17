package com.odeysys.admin.lookup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.lookup.dto.UserTypeOption;
import com.odeysys.admin.lookup.service.LookupService;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
import com.odeysys.admin.role.repository.RoleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The drop-downs of the staff pages and their SQL, run for real against an in-memory copy of the tables. */
class DropDownSqlTest {

    private final AdminSessionUser superAdmin = user(1, 1);
    private final AdminSessionUser companyStaff = user(2, 2);
    private final AdminSessionUser branchAdmin = user(6, 6);

    private EmbeddedDatabase database;
    private LookupService lookups;
    private OperatingCountryService countries;
    private BranchService branches;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE"
                        + ";NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        JdbcClient jdbc = JdbcClient.create(database);
        List.of("CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(50), INT_CODE INT, VALUE VARCHAR(50))",
                "CREATE TABLE TT_TS_ROLE (ROLE_ID INT PRIMARY KEY, ROLE_NAME VARCHAR(50), STATUS INT, APPROVAL_STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT PRIMARY KEY, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, STATUS INT,
                            APPROVAL_STATUS INT, COUNTRY_ID INT, CURRENCY_ID INT, APPROVAL_USER_ID INT, LAST_MOD_TIME DATETIME)""",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT PRIMARY KEY, COUNTRY_NAME VARCHAR(125))",
                "CREATE TABLE TT_CURRENCY (CURRENCY_ID INT PRIMARY KEY, CURRENCY_NAME VARCHAR(125))",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                """
                        INSERT INTO TT_ENUM_VALUES VALUES ('USER_TYPE', 1, 'SuperAdmin'), ('USER_TYPE', 3, 'AgencyUser'),
                            ('USER_TYPE', 4, 'StaffUser'), ('USER_TYPE', 6, 'Branch Admin'), ('USER_TYPE', 7, 'MidOffice Admin'),
                            ('USER_TYPE', 8, 'MidOffice Staff'), ('STATUS', 4, 'Other')""",
                """
                        INSERT INTO TT_TS_ROLE VALUES (1, 'Support', 1, 1), (2, 'Sales', 1, 1), (3, 'Off', 0, 1),
                            (4, 'Waiting', 1, 0), (5, 'BranchAdminRole', 1, 1), (6, 'MidofficeStaffRole', 1, 1)""",
                "INSERT INTO TT_COUNTRY VALUES (20, 'Egypt')",
                "INSERT INTO TT_CURRENCY VALUES (30, 'Pound')",
                """
                        INSERT INTO TT_USER_GROUP VALUES (100, 'Egypt Office', 0), (101, 'Old Office', 0), (102, 'Nowhere', 0),
                            (200, 'Giza', 100), (201, 'Cairo', 100), (202, 'Closed', 100), (203, 'Waiting', 100), (204, 'Alex', 101)""",
                """
                        INSERT INTO TT_ORGANIZATION VALUES
                            ('OC1', 100, 1, 1, 1, 20, 30, 2, '2026-01-01'), ('OC2', 101, 1, 0, 1, 20, 30, 0, '2026-01-03'),
                            ('OC3', 102, 1, 1, 1, 99, 30, 0, '2026-01-02'),
                            ('B1', 200, 2, 1, 1, 20, 30, 0, '2026-01-01'), ('B2', 201, 2, 1, 1, 20, 30, 0, '2026-01-01'),
                            ('B3', 202, 2, 0, 1, 20, 30, 0, '2026-01-01'), ('B4', 203, 2, 1, 0, 20, 30, 0, '2026-01-01'),
                            ('B5', 204, 2, 1, 1, 20, 30, 0, '2026-01-01')""",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (201, 6), (202, 6)")
                .forEach(sql -> jdbc.sql(sql).update());
        lookups = new LookupService(new EnumValueRepository(jdbc), new RoleRepository(jdbc));
        countries = new OperatingCountryService(new OperatingCountryRepository(jdbc));
        branches = new BranchService(new BranchRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    @Test
    void userTypesDependOnTheLoggedInUser() {
        assertThat(lookups.userTypes(superAdmin)).extracting(UserTypeOption::id).containsExactly(4, 6, 7, 8);
        assertThat(lookups.userTypes(user(7, 7))).containsExactly(new UserTypeOption(8, "MidOffice Staff"));
        for (int type : List.of(2, 4, 6, 8)) {
            assertThat(lookups.userTypes(user(9, type))).containsExactly(new UserTypeOption(4, "StaffUser"));
        }
    }

    @Test
    void rolesAreUsableAndNotFixed() {
        assertThat(lookups.userRoles()).containsExactly(new IdName(2, "Sales"), new IdName(1, "Support"));
    }

    @Test
    void countriesAreFilteredAndPaged() {
        OperatingCountryRow egypt = new OperatingCountryRow(100, "Egypt Office", 20, 1, "Egypt", "Pound", 1,
                "Egypt Office(Egypt)");
        assertThat(countries.search(superAdmin, null, null, 1, null, null).payload()).hasSize(2).contains(egypt)
                .extracting(OperatingCountryRow::groupedName).first().isEqualTo("Nowhere()");
        assertThat(ids(superAdmin, null, null, -1)).as("last changed first").containsExactly(101, 102, 100);
        assertThat(ids(superAdmin, "Office", 20, 1)).containsExactly(100);
        assertThat(ids(superAdmin, "%", null, 1)).isEmpty();
        assertThat(ids(companyStaff, null, null, -1)).containsExactly(100);
        assertThat(countries.search(superAdmin, null, null, -1, 2, 2)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).containsExactly(egypt);
        });
    }

    private List<Integer> ids(AdminSessionUser user, String name, Integer countryId, int status) {
        return countries.search(user, name, countryId, status, null, null).payload().stream()
                .map(OperatingCountryRow::operatingCountryId).toList();
    }

    @Test
    void branchListShowsTheUsersOwnBranches() {
        assertThat(branches.branches(superAdmin, 1)).extracting(BranchOption::name)
                .containsExactly("Alex", "Cairo", "Giza", "Waiting");
        assertThat(branches.branches(branchAdmin, 1)).containsExactly(new BranchOption("Cairo", "B2", 201));
        assertThat(branches.branches(branchAdmin, -1)).extracting(BranchOption::id).containsExactly(201, 202);
    }

    @Test
    void branchesByCountryAreActiveAndApproved() {
        assertThat(branches.branchesByCountry(List.of(100))).containsExactly(new IdName(201, "Cairo"), new IdName(200, "Giza"));
        assertThat(branches.branchesByCountry(List.of(100, 101))).extracting(IdName::id).containsExactly(204, 201, 200);
        assertThat(branches.branchesByCountry(List.of())).isEmpty();
    }
}
