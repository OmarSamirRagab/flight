package com.odeysys.admin.orgcategory;

import com.odeysys.admin.orgcategory.dto.OrgCategory;
import com.odeysys.admin.orgcategory.dto.OrgCategory.Option;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository;
import com.odeysys.admin.orgcategory.repository.OrgCategoryRepository.Filter;
import com.odeysys.admin.orgcategory.service.OrgCategoryService;
import com.odeysys.common.error.exception.ConflictException;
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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The categories and their SQL, run for real against an in-memory copy of the tables. */
class OrgCategorySqlTest {

    private static final Option HOTEL = new Option(5, "Hotel", true, true);
    private static final Option CAR = new Option(6, "Car", true, false);
    private static final Option BOAT = new Option(7, "Boat", false, false);
    private static final OrgCategory PRODUCT = new OrgCategory(2, "Product", false, true, true, List.of(HOTEL, CAR, BOAT), true, true);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private OrgCategoryService service;
    private TransactionTemplate transaction;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database));
        List.of("""
                        CREATE TABLE TT_ORG_CATEGORIES (CATEGORY_ID INT AUTO_INCREMENT(100) PRIMARY KEY, IS_MANDATORY BIT,
                            IS_MULTI_SELECT BIT, CATEGORY_NAME VARCHAR(255) NOT NULL UNIQUE, HAS_DEFAULT_VALUE BIT, STATUS BIT,
                            CAN_EDIT TINYINT NOT NULL)""",
                """
                        CREATE TABLE TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ATTRIBUTE_ID INT AUTO_INCREMENT(100) PRIMARY KEY, IS_DEFAULT BIT,
                            ATTRIBUTE_NAME VARCHAR(255), STATUS BIT, CATEGORY_ID INT, UNIQUE (CATEGORY_ID, ATTRIBUTE_NAME))""",
                "CREATE TABLE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID INT PRIMARY KEY, CATEGORY_ATTRIBUTE_ID INT, STATUS TINYINT)",
                "CREATE TABLE TT_AGENCY_ASSIGNED_ATTRIBUTES (ATTRIBUTE_ASSIGNMENT_ID INT, AGENCY_ID INT, CATEGORY_ATTRIBUTE_ID INT)",
                "INSERT INTO TT_ORG_CATEGORIES VALUES (1, TRUE, FALSE, 'Classification', TRUE, TRUE, 0), (2, FALSE, TRUE, 'Product', TRUE, TRUE, 1),"
                        + " (3, FALSE, FALSE, 'Old', FALSE, FALSE, 1), (4, FALSE, FALSE, 'Bare', FALSE, TRUE, 1)",
                "INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES VALUES (1, TRUE, 'C', TRUE, 1), (5, TRUE, 'Hotel', TRUE, 2),"
                        + " (6, FALSE, 'Car', TRUE, 2), (7, FALSE, 'Boat', FALSE, 2), (8, FALSE, 'X', TRUE, 3)",
                "INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS VALUES (10, 1, 1), (50, 5, 1), (60, 8, 0)",
                "INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES VALUES (10, 101, 1), (50, 101, 5)")
                .forEach(sql -> jdbc.sql(sql).update());
        service = new OrgCategoryService(new OrgCategoryRepository(jdbc));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private List<Integer> ids(Filter filter) {
        return service.search(filter, null, null).payload().stream().map(OrgCategory::id).toList();
    }

    @Test
    void searches() {
        assertThat(ids(new Filter(null, null, null, null, null, null))).containsExactly(1, 2, 3, 4);
        assertThat(ids(new Filter("o", null, null, null, null, null))).containsExactly(1, 2);
        assertThat(ids(new Filter("%", null, null, null, null, null))).isEmpty();
        assertThat(ids(new Filter("", true, null, null, true, null))).containsExactly(1);
        assertThat(ids(new Filter(null, null, true, null, null, null))).containsExactly(2);
        assertThat(ids(new Filter(null, null, null, false, null, true))).containsExactly(3, 4);
        assertThat(ids(new Filter(null, null, null, null, false, null))).containsExactly(3);
        assertThat(service.search(Filter.active(), 2, 1)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).containsExactly(PRODUCT);
        });
    }

    @Test
    void findsWhatCanBeAssigned() {
        assertThat(service.findUnassigned()).containsExactly(PRODUCT.withOptions(List.of(CAR)));
    }

    @Test
    void findsOne() {
        assertThat(service.get(2)).isEqualTo(PRODUCT);
        assertThatThrownBy(() -> service.get(9)).isInstanceOf(NotFoundException.class)
                .hasMessage("OrganizationCategory not found for id: 9");
    }

    @Test
    void creates() {
        OrgCategory created = service.create(new OrgCategory(2, "Size", true, false, null,
                List.of(new Option(null, "Big", true, null), new Option(5, "Small", false, true)), true, null));
        assertThat(created.options()).extracting(Option::name).containsExactly("Big", "Small");
        assertThat(created.options()).extracting(Option::isDefault).containsExactly(false, true);
        assertThat(created).isEqualTo(new OrgCategory(created.id(), "Size", true, false, false, created.options(), true, true));
        assertThat(service.get(2)).as("ids sent for a new category do not count").isEqualTo(PRODUCT);
    }

    private static OrgCategory request(String name, boolean mandatory, boolean multiselect, Option... options) {
        return new OrgCategory(null, name, mandatory, multiselect, null, List.of(options), true, null);
    }

    private void conflict(Runnable call, String message) {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> call.run())).isInstanceOf(ConflictException.class)
                .hasMessage(message);
    }

    @Test
    void refusesToCreate() {
        Option on = new Option(null, "On", true, null);
        Option off = new Option(null, "Off", false, null);
        conflict(() -> service.create(request("New", false, false, on, on)), "Duplicate Category Option name found: On");
        conflict(() -> service.create(request("New", true, false)), "Mandatory category must have exactly one option at least ");
        conflict(() -> service.create(request("New", true, false, off)), "Mandatory category must have at least one option activated ");
        conflict(() -> service.create(request("Product", false, false, on)),
                "duplicate entry value already exist and shouldn't be duplicated : Product");
        assertThat(ids(new Filter(null, null, null, null, null, null))).containsExactly(1, 2, 3, 4);
    }

    @Test
    void updates() {
        OrgCategory updated = service.update(2, request("Products", true, false, new Option(5, "Hotels", true, null),
                new Option(0, "Train", true, null)));
        Option train = updated.options().getLast();
        assertThat(train.name()).isEqualTo("Train");
        assertThat(updated).as("what is not sent stays").isEqualTo(new OrgCategory(2, "Products", true, false, true,
                List.of(new Option(5, "Hotels", true, true), CAR, BOAT, train), true, true));
        assertThat(service.update(2, new OrgCategory(9, "Products", false, true, false, List.of(new Option(5, "Hotels", true, false)), true,
                true))).satisfies(category -> {
                    assertThat(category.haveDefaultValue()).isFalse();
                    assertThat(category.options().getFirst().isDefault()).isFalse();
                });
    }

    @Test
    void refusesToUpdate() {
        String assigned = "Can't disable this Category/Attribute , you will have to disable Assignation first!";
        conflict(() -> service.update(2, request("Product", false, true, new Option(5, "Hotel", false, null))), assigned);
        conflict(() -> service.update(2, new OrgCategory(null, "Product", false, true, null, List.of(), false, null)), assigned);
        conflict(() -> service.update(2, request("Old", false, true)),
                "duplicate entry value already exist and shouldn't be duplicated : Old");
        conflict(() -> service.update(2, request("Product", false, true, new Option(null, "Car", true, null))),
                "duplicate entry value already exist and shouldn't be duplicated : Car");
        conflict(() -> service.update(2, request("Product", false, true, new Option(8, "X", true, null))),
                "no category Option found for ID: 8");
        conflict(() -> service.update(1, request("Classes", false, false)), "This category cannot be edited.");
        jdbc.sql("INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES VALUES (60, 101, 6)").update();
        conflict(() -> service.update(2, request("Product", false, false)),
                "Multi-Select cannot be disabled while agencies are assigned to multiple attributes under this category");
        assertThatThrownBy(() -> service.update(9, request("New", false, true))).isInstanceOf(NotFoundException.class);
        assertThat(service.get(2)).as("nothing of a refused change stays").isEqualTo(PRODUCT);
    }

    @Test
    void changesTheStatus() {
        assertThat(service.updateStatus(3, true).status()).isTrue();
        assertThat(service.updateStatus(3, false).status()).as("its assignment is inactive").isFalse();
        assertThat(service.updateStatus(4, false).options()).isEmpty();
        conflict(() -> service.updateStatus(2, false),
                "Can't disable this Category/Attribute , you will have to disable Assignation first!");
        conflict(() -> service.updateStatus(1, false), "This category cannot be edited.");
        assertThat(service.get(2).status()).isTrue();
        assertThatThrownBy(() -> service.updateStatus(9, true)).isInstanceOf(NotFoundException.class);
    }
}
