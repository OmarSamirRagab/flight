package com.odeysys.admin.operatingcountry;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.CountryBranch;
import com.odeysys.admin.branch.dto.CountryPos;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.location.dto.CodedRow;
import com.odeysys.admin.location.repository.LocationRepository;
import com.odeysys.admin.location.service.LocationService;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryApproval;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryDetails;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRequest;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryUpdate;
import com.odeysys.admin.operatingcountry.repository.OperatingCountryRepository;
import com.odeysys.admin.operatingcountry.service.OperatingCountryService;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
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

/** Operating countries and the lists of their page, with the SQL run for real against an in-memory copy of the tables. */
class OperatingCountrySqlTest {

    private final AdminSessionUser superAdmin = user(1, 1, null);
    private final AdminSessionUser companyStaff = user(2, 2, 8);
    private final AdminSessionUser branchAdmin = user(6, 6, 7);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private OperatingCountryService countries;
    private BranchService branches;
    private LocationService locations;

    private static AdminSessionUser user(int id, int type, Integer approvalId) {
        return AdminSessionUser.builder().userId(id).userType(type).approvalId(approvalId).siteId(1).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_USER_GROUP (GROUP_ID INT AUTO_INCREMENT PRIMARY KEY, SITE_ID INT, GROUP_NAME VARCHAR(100),
                            GROUP_LEVEL INT, PARENT_GROUP INT, STATUS INT, CREATION_TIME DATETIME, CREATED_BY INT, LAST_UPDATED_BY INT)""",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50) PRIMARY KEY, GROUP_ID INT UNIQUE, ORGANIZATION_TYPE INT,
                            STATUS INT, APPROVAL_STATUS INT, COUNTRY_ID INT, CITY_ID INT, CURRENCY_ID INT, APPROVAL_USER_ID INT,
                            APPROVAL_BY INT, APPROVAL_DATE DATETIME, APPROVAL_REMARKS VARCHAR(225), CREATED_BY INT, LAST_UPDATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, TRANSACTION_ID BIGINT, POS_OBJECT_ID VARCHAR(50))""",
                "CREATE TABLE TAB_SEQUENCE_MANAGER (SEQ_NAME VARCHAR(20), SEQ_VALUE BIGINT)",
                """
                        CREATE TABLE TT_COUNTRY (COUNTRY_ID INT PRIMARY KEY, COUNTRY_NAME VARCHAR(125), COUNTRY_CODE VARCHAR(125),
                            STATUS INT, APPROVAL_STATUS INT, APPROVAL_USER_ID INT)""",
                """
                        CREATE TABLE TT_CURRENCY (CURRENCY_ID INT PRIMARY KEY, CURRENCY_NAME VARCHAR(125), CURRENCY_CODE VARCHAR(10),
                            STATUS INT, APPROVAL_STATUS INT, APPROVAL_USER_ID INT, LAST_MOD_TIME DATETIME)""",
                "CREATE TABLE TT_CITY (CITY_ID INT PRIMARY KEY, CITY_NAME VARCHAR(125))",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_TS_AIRLINES (CONTENT_ID INT PRIMARY KEY, STATUS INT, APPROVAL_STATUS INT)",
                """
                        CREATE TABLE TT_TS_AIRLINE_COUNTRY (CONTENT_ID INT, COUNTRY_ID INT, SEQUENCE INT,
                            PRIMARY KEY (CONTENT_ID, COUNTRY_ID, SEQUENCE))""",
                "INSERT INTO TAB_SEQUENCE_MANAGER VALUES ('COM', 167), ('BRN', 567)",
                "INSERT INTO TT_COUNTRY VALUES (20, 'Egypt', 'EG', 1, 1, 2), (21, 'Aruba', 'AW', 1, 1, 0), (22, 'Old', 'OL', 0, 2, 0)",
                """
                        INSERT INTO TT_CURRENCY VALUES (30, 'Pound', 'EGP', 1, 1, 0, '2026-01-01'), (31, 'Dollar', 'USD', 1, 1, 2, '2026-01-01'),
                            (32, 'Lira', 'ITL', 0, 1, 0, '2026-01-01')""",
                "INSERT INTO TT_CITY VALUES (40, 'Cairo')",
                """
                        INSERT INTO TT_USER_GROUP (GROUP_ID, GROUP_NAME, GROUP_LEVEL, PARENT_GROUP, STATUS, CREATED_BY) VALUES
                            (100, 'Egypt Office', 2, 0, 0, 5), (101, 'Twin', 2, 0, 0, 5), (102, 'Twin', 2, 0, 0, 5),
                            (103, 'Refused', 2, 0, 0, 5), (200, 'Giza', 2, 100, 0, 5), (201, 'Alex', 2, 100, 0, 5),
                            (202, 'Waiting', 2, 100, 0, 5), (203, 'Oranjestad', 2, 101, 0, 5)""",
                "ALTER TABLE TT_USER_GROUP ALTER COLUMN GROUP_ID RESTART WITH 300",
                """
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, ORGANIZATION_TYPE, STATUS, APPROVAL_STATUS, COUNTRY_ID,
                            CITY_ID, CURRENCY_ID, APPROVAL_USER_ID, CREATED_BY) VALUES
                            ('COM1', 100, 1, 1, 1, 20, NULL, 30, 9, 5), ('COM2', 101, 1, 1, 1, 21, NULL, 31, 9, 5),
                            ('COM3', 102, 1, 0, 0, 21, NULL, 31, 9, 5), ('COM4', 103, 1, 0, 2, 21, NULL, 31, 9, 5),
                            ('BRN1', 200, 2, 1, 1, 20, 40, NULL, 0, 5), ('BRN2', 201, 2, 0, 1, 20, 99, NULL, 0, 5),
                            ('BRN3', 202, 2, 0, 0, 20, 40, NULL, 0, 5), ('BRN4', 203, 2, 1, 1, 21, 40, NULL, 0, 5)""",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (200, 6), (202, 6)",
                "INSERT INTO TT_TS_AIRLINES VALUES (1, 1, 1), (2, 1, 1), (3, 0, 1), (4, 1, 0)",
                "INSERT INTO TT_TS_AIRLINE_COUNTRY VALUES (1, 21, 1)")
                .forEach(sql -> jdbc.sql(sql).update());
        countries = new OperatingCountryService(new OperatingCountryRepository(jdbc));
        branches = new BranchService(new BranchRepository(jdbc), null, null);
        locations = new LocationService(new LocationRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private Map<String, Object> row(int id) {
        return jdbc.sql("""
                SELECT o.*, g.GROUP_NAME, g.GROUP_LEVEL, g.PARENT_GROUP, g.SITE_ID, g.STATUS AS GROUP_STATUS,
                    g.LAST_UPDATED_BY AS GROUP_UPDATED_BY
                FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID WHERE o.GROUP_ID = ?""")
                .param(id).query().singleRow();
    }

    private int airlines(int countryId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_AIRLINE_COUNTRY WHERE COUNTRY_ID = ?").param(countryId).query(Integer.class).single();
    }

    @Test
    void sendsOneForTheEditPage() {
        assertThat(countries.get(100)).isEqualTo(new OperatingCountryDetails(100, "Egypt Office", 20, 30, "", "Egypt", "Pound"));
        assertThatThrownBy(() -> countries.get(200)).as("a branch").isInstanceOf(NotFoundException.class);
    }

    @Test
    void knowsTakenNames() {
        assertThat(countries.isDuplicate(" Egypt Office ", null)).isTrue();
        assertThat(countries.isDuplicate("Egypt Office", 100)).isFalse();
        assertThat(countries.isDuplicate("Egypt Office", 101)).isTrue();
        assertThat(countries.isDuplicate("Twin", 101)).as("its own name, although shared").isFalse();
        assertThat(countries.isDuplicate("Refused", null)).isFalse();
        assertThat(countries.isDuplicate("Giza", null)).as("a branch counts").isTrue();
        assertThat(countries.isDuplicate("New", null)).isFalse();
    }

    @Test
    void addsAClosedOneWaitingForApproval() {
        countries.add(branchAdmin, new OperatingCountryRequest(" New ", 20, 30));
        assertThat(row(300)).containsEntry("ORGANIZATION_ID", "COM168").containsEntry("ORGANIZATION_TYPE", 1)
                .containsEntry("GROUP_NAME", "New").containsEntry("GROUP_LEVEL", 2).containsEntry("PARENT_GROUP", 0)
                .containsEntry("SITE_ID", 1).containsEntry("GROUP_STATUS", 0).containsEntry("STATUS", 0)
                .containsEntry("APPROVAL_STATUS", 0).containsEntry("APPROVAL_USER_ID", 7).containsEntry("COUNTRY_ID", 20)
                .containsEntry("CURRENCY_ID", 30).containsEntry("CREATED_BY", 6).containsEntry("APPROVAL_BY", null);
        assertThat(airlines(20)).as("two usable airlines in three lists").isEqualTo(6);
        countries.add(superAdmin, new OperatingCountryRequest("Newer", 21, 30));
        assertThat(row(301)).containsEntry("ORGANIZATION_ID", "COM169").containsEntry("APPROVAL_USER_ID", 0);
        assertThat(airlines(21)).as("already mapped").isEqualTo(1);
        countries.add(user(4, 4, null), new OperatingCountryRequest("Newest", 21, 30));
        assertThat(row(302)).containsEntry("APPROVAL_USER_ID", -1);
        assertThat(jdbc.sql("SELECT SEQ_VALUE FROM TAB_SEQUENCE_MANAGER ORDER BY SEQ_NAME").query(Long.class).list())
                .containsExactly(567L, 170L);
        assertThatThrownBy(() -> countries.add(superAdmin, new OperatingCountryRequest("New", 20, 30)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void anEditDecidesOrSendsForApproval() {
        countries.update(branchAdmin, 100, new OperatingCountryUpdate(" Egypt ", 20, 31, 0, " please "));
        assertThat(row(100)).containsEntry("GROUP_NAME", "Egypt").containsEntry("GROUP_UPDATED_BY", 6)
                .containsEntry("CURRENCY_ID", 31).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_REMARKS", "please").containsEntry("APPROVAL_DATE", null).containsEntry("APPROVAL_BY", 0)
                .containsEntry("APPROVAL_USER_ID", 7).containsEntry("POS_OBJECT_ID", "COM1").containsEntry("CREATED_BY", 5);
        countries.update(superAdmin, 100, new OperatingCountryUpdate("Egypt", null, null, 1, "ok"));
        assertThat(row(100)).containsEntry("COUNTRY_ID", 20).containsEntry("CURRENCY_ID", 31).containsEntry("STATUS", 1)
                .containsEntry("APPROVAL_STATUS", 1).containsEntry("APPROVAL_BY", 1).containsEntry("APPROVAL_USER_ID", 0);
        assertThat(row(100).get("APPROVAL_DATE")).isNotNull();
        assertThat(row(100).get("TRANSACTION_ID")).isNotNull();
        countries.update(companyStaff, 100, new OperatingCountryUpdate("Egypt", 20, 31, null, "later"));
        assertThat(row(100)).as("company staff sign every edit").containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_BY", 2).containsEntry("APPROVAL_USER_ID", 0);
        assertThat(row(101)).as("the others stay").containsEntry("STATUS", 1).containsEntry("GROUP_NAME", "Twin");
    }

    @Test
    void refusesEdits() {
        assertThatThrownBy(() -> countries.update(superAdmin, 100, new OperatingCountryUpdate("Twin", 20, 30, 1, "x")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> countries.update(superAdmin, 200, new OperatingCountryUpdate("X", 20, 30, 1, "x")))
                .isInstanceOf(NotFoundException.class);
        countries.update(superAdmin, 101, new OperatingCountryUpdate("Twin", 21, 31, 1, "its own name"));
    }

    @Test
    void approvesAndRejects() {
        countries.approveOrReject(branchAdmin, new OperatingCountryApproval(103, 1, " fine "));
        assertThat(row(103)).containsEntry("STATUS", 1).containsEntry("APPROVAL_STATUS", 1).containsEntry("APPROVAL_REMARKS", "fine")
                .containsEntry("APPROVAL_BY", 6).containsEntry("APPROVAL_USER_ID", 9).containsEntry("POS_OBJECT_ID", "COM4");
        countries.approveOrReject(branchAdmin, new OperatingCountryApproval(103, 2, null));
        assertThat(row(103)).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 2).containsEntry("APPROVAL_REMARKS", "");
        assertThatThrownBy(() -> countries.approveOrReject(superAdmin, new OperatingCountryApproval(102, 1, "")))
                .isInstanceOf(ConflictException.class).hasMessage("One of the operating country with same name already exist.");
        assertThat(row(102)).containsEntry("APPROVAL_STATUS", 0);
        countries.approveOrReject(superAdmin, new OperatingCountryApproval(102, 2, ""));
        assertThat(row(102)).containsEntry("APPROVAL_STATUS", 2);
        assertThatThrownBy(() -> countries.approveOrReject(superAdmin, new OperatingCountryApproval(200, 1, "")))
                .as("a branch").isInstanceOf(NotFoundException.class);
    }

    @Test
    void listsTheBranchesOfACountry() {
        assertThat(branches.branchesOfCountry(100, null, null).payload()).containsExactly(
                new CountryBranch("BRN2", "Alex", "Egypt", ""), new CountryBranch("BRN1", "Giza", "Egypt", "Cairo"),
                new CountryBranch("BRN3", "Waiting", "Egypt", "Cairo"));
        assertThat(branches.branchesOfCountry(100, 2, 2)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).extracting(CountryBranch::code).containsExactly("BRN3");
        });
        assertThat(branches.branchesOfCountry(102, 1, 5).payload()).isEmpty();
    }

    @Test
    void groupsTheUsersBranchesByCountry() {
        assertThat(branches.countryPos(superAdmin)).containsExactly(
                new CountryPos("Aruba", 21, "AW", List.of(new IdName(203, "Oranjestad"))),
                new CountryPos("Egypt", 20, "EG", List.of(new IdName(201, "Alex"), new IdName(200, "Giza"))));
        assertThat(branches.countryPos(branchAdmin)).containsExactly(
                new CountryPos("Egypt", 20, "EG", List.of(new IdName(200, "Giza"))));
    }

    @Test
    void listsCountriesAndCurrencies() {
        assertThat(locations.countries(branchAdmin, null, null, 1, null, null)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(2);
            assertThat(page.payload()).containsExactly(new CodedRow(20, "Egypt", "EG", 1, 1), new CodedRow(21, "Aruba", "AW", 1, 1));
        });
        assertThat(locations.countries(superAdmin, "O", "l", -1, null, null).payload()).extracting(CodedRow::id).containsExactly(22);
        assertThat(locations.countries(companyStaff, null, null, 1, null, null).payload()).extracting(CodedRow::id).containsExactly(20);
        assertThat(locations.currencies(superAdmin, null, "", 1, null, null).payload())
                .containsExactly(new CodedRow(31, "Dollar", "USD", 1, 1), new CodedRow(30, "Pound", "EGP", 1, 1));
        assertThat(locations.currencies(superAdmin, null, null, -1, 2, 2)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).extracting(CodedRow::id).containsExactly(30);
        });
        assertThat(locations.currencies(superAdmin, "EG", "Pou", -1, null, null).total()).isEqualTo(1);
        assertThat(locations.currencies(companyStaff, null, null, 1, null, null).payload()).extracting(CodedRow::id).containsExactly(31);
    }
}
