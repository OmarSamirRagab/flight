package com.odeysys.admin.lookup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.admin.location.repository.LocationRepository;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.admin.lookup.dto.PaymentModeOption;
import com.odeysys.admin.lookup.dto.UserTypeOption;
import com.odeysys.admin.lookup.repository.PaymentModeRepository;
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

/** The drop-downs of the staff and agency pages and their SQL, run for real against an in-memory copy of the tables. */
class DropDownSqlTest {

    private final AdminSessionUser superAdmin = user(1, 1);
    private final AdminSessionUser companyStaff = user(2, 2);
    private final AdminSessionUser branchAdmin = user(6, 6);

    private EmbeddedDatabase database;
    private LookupService lookups;
    private OperatingCountryService countries;
    private BranchService branches;
    private LocationService locations;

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
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (201, 6), (202, 6)",
                """
                        CREATE TABLE TT_STATE (STATE_ID INT, STATE_CODE VARCHAR(125), STATE_NAME VARCHAR(125), COUNTRY_ID INT,
                            STATUS INT, APPROVAL_STATUS INT, APPROVAL_USER_ID INT)""",
                """
                        CREATE TABLE TT_CITY (CITY_ID INT, CITY_CODE VARCHAR(50), CITY_NAME VARCHAR(125), COUNTRY_ID INT, STATE_ID INT,
                            STATE_CODE VARCHAR(50), STATUS INT, APPROVAL_STATUS INT, APPROVAL_USER_ID INT)""",
                """
                        CREATE TABLE TT_TS_PAYMENT_MODE (PAYMENT_MODE_ID INT, PAYMENT_MODE_NAME VARCHAR(100), STATUS INT, THROUGH_PG INT,
                            SURCHARGE_PERCENT DECIMAL(5,2), USAGE_SCOPE INT, SUPPORTS_ALL_CURRENCIES TINYINT(1))""",
                "CREATE TABLE TT_TS_PAYMENT_MODE_CURRENCY (ID INT, PAYMENT_MODE_ID INT, CURRENCY_CODE CHAR(3))",
                """
                        INSERT INTO TT_STATE VALUES (31, 'GZ', 'Giza', 20, 1, 1, 1), (30, 'CAI', 'Cairo', 20, 1, 1, 2),
                            (32, 'OLD', 'Old', 20, 0, 1, 1), (33, 'X', 'Elsewhere', 99, 1, 1, 1)""",
                """
                        INSERT INTO TT_CITY VALUES (41, 'CAI', 'Cairo', 20, 30, 'CAI', 1, 1, 2), (42, 'HLW', 'Helwan', 20, 30, 'CAI', 1, 1, 1),
                            (43, 'SPX', 'October', 20, 31, 'GZ', 1, 1, 1), (44, NULL, 'Closed', 20, 30, NULL, 0, 2, 1)""",
                """
                        INSERT INTO TT_TS_PAYMENT_MODE VALUES (14, 'BANQUE MISR', 1, 1, 2.50, 3, 1), (1, 'Cash', 1, 0, NULL, 1, 1),
                            (16, 'CREDIT CARD ONLINE', 1, 1, NULL, 2, 0), (17, 'Old', 0, 1, NULL, 3, 1)""",
                "INSERT INTO TT_TS_PAYMENT_MODE_CURRENCY VALUES (1, 16, 'EGP'), (2, 16, 'USD'), (3, 14, 'EGP')")
                .forEach(sql -> jdbc.sql(sql).update());
        lookups = new LookupService(new EnumValueRepository(jdbc), new RoleRepository(jdbc), new PaymentModeRepository(jdbc));
        locations = new LocationService(new LocationRepository(jdbc));
        countries = new OperatingCountryService(new OperatingCountryRepository(jdbc));
        branches = new BranchService(new BranchRepository(jdbc), null, null);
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
    void paymentModesAreActive() {
        assertThat(lookups.paymentModes()).containsExactly(
                new PaymentModeOption(1, "Cash", false, null, false, 1, true, List.of()),
                new PaymentModeOption(14, "BANQUE MISR", true, 2.5, true, 3, true, List.of()),
                new PaymentModeOption(16, "CREDIT CARD ONLINE", true, null, true, 2, false, List.of("EGP", "USD")));
    }

    @Test
    void statesAreFilteredAndPaged() {
        StateSearchRequest egypt = new StateSearchRequest(null, null, 20, 1);
        StateRow cairo = new StateRow(30, "CAI", "Cairo", "Egypt", 20, 1, 1);
        assertThat(locations.states(branchAdmin, egypt, null, null)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(2);
            assertThat(page.payload()).containsExactly(cairo, new StateRow(31, "GZ", "Giza", "Egypt", 20, 1, 1));
        });
        assertThat(locations.states(superAdmin, egypt, 2, 1)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(2);
            assertThat(page.payload()).extracting(StateRow::id).containsExactly(31);
        });
        assertThat(locations.states(companyStaff, egypt, null, null).payload()).containsExactly(cairo);
        assertThat(locations.states(superAdmin, new StateSearchRequest(" ", "", 0, -1), null, null).total()).isEqualTo(4);
        assertThat(locations.states(superAdmin, new StateSearchRequest("where", "X", 0, 1), null, null).payload())
                .containsExactly(new StateRow(33, "X", "Elsewhere", null, 99, 1, 1));
        assertThat(locations.states(superAdmin, new StateSearchRequest("%", null, 0, -1), null, null).payload()).isEmpty();
    }

    @Test
    void citiesAreFilteredAndPaged() {
        assertThat(locations.cities(branchAdmin, new CitySearch(30, null, null, null, null, 1), null, null)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(2);
            assertThat(page.payload()).containsExactly(new CityRow(41, "Cairo", "Egypt", "CAI", 1, 1),
                    new CityRow(42, "Helwan", "Egypt", "HLW", 1, 1));
        });
        assertThat(cities(superAdmin, new CitySearch(null, null, 20, null, null, -1))).containsExactly(41, 42, 43, 44);
        assertThat(cities(superAdmin, new CitySearch(null, "GZ", 20, "Octo", "SP", 1))).containsExactly(43);
        assertThat(cities(companyStaff, new CitySearch(30, null, null, null, null, 1))).containsExactly(41);
        assertThat(locations.cities(superAdmin, new CitySearch(null, null, null, null, null, -1), 2, 3).payload())
                .extracting(CityRow::cityId).containsExactly(44);
    }

    private List<Integer> cities(AdminSessionUser user, CitySearch search) {
        return locations.cities(user, search, null, null).payload().stream().map(CityRow::cityId).toList();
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
