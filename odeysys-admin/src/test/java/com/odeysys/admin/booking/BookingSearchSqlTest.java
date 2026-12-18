package com.odeysys.admin.booking;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.booking.dto.BookingSearchRequest;
import com.odeysys.admin.booking.dto.BookingSearchRow;
import com.odeysys.admin.booking.repository.BookingSearchRepository;
import com.odeysys.admin.booking.service.BookingSearchService;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.common.bookingdetails.repository.OrderWorkflowRepository;
import com.odeysys.common.bookingdetails.service.OrderLockService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.settings.service.SystemSettingService;
import com.odeysys.common.user.repository.UserRepository;
import com.odeysys.common.web.PaginatedResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The booking search and the lock with their SQL, run for real against an in-memory copy of the tables. */
class BookingSearchSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).build();

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private BookingSearchService service;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_AGENT_ORDER (ID INT, ORDER_ID VARCHAR(50), AGENCY_ID VARCHAR(50), BRANCH_ID VARCHAR(50),
                            ORDER_TYPE INT, CREATION_TIME DATETIME, CREATED_BY INT, LAST_MOD_TIME DATETIME, ODEYSYS_BOOKING_STATUS INT,
                            LOCKED_STATUS INT, LAST_LOCK_ACQUIRED_BY INT, LAST_LOCK_ACQUIRED_DATE DATETIME)""",
                """
                        CREATE TABLE TT_TS_AGENT_ORDER_CUSTOMER (ID INT, CUSTOMER_SEQ INT, FIRST_NAME VARCHAR(80),
                            LAST_NAME VARCHAR(80), EMAIL_ID VARCHAR(100))""",
                """
                        CREATE TABLE TT_TS_AGENT_ORDER_PRODUCT_REF (ID INT, SEQUENCE INT, PRODUCT_TYPE INT, BOOKING_REF_NO VARCHAR(50),
                            AGENT_BOOKING_STATUS INT, PRE_AGENT_BOOKING_STATUS INT, LOCKED_STATUS INT, LOCKED_RELEASED_BY INT,
                            LOCK_ACQUIRED_RELEASED_DATE DATETIME, LAST_MOD_TIME DATETIME, LAST_UPDATED_BY INT)""",
                """
                        CREATE TABLE TT_TS_AGENT_ORDER_LOCK_HISTORY (ID INT, LOCK_SEQ INT, LOCKED_STATUS INT, LOCKED_DATE_TIME DATETIME,
                            LOCKED_OR_RELASED_BY INT)""",
                """
                        CREATE TABLE TT_TS_AGENT_BOOKING_REF_LOCK_HIST (ID INT, LOCK_SEQ INT, BOOKING_REF_NO VARCHAR(50),
                            LOCKED_STATUS INT, LOCKED_DATE_TIME DATETIME, LOCKED_OR_RELASED_BY INT)""",
                "CREATE TABLE TT_TS_FLIGHT_BOOK (ID INT, ORDER_ID VARCHAR(50), FB_BOOKING_REF_NO VARCHAR(50))",
                "CREATE TABLE TT_TS_FB_PASSENGER_DETAIL (ID INT, FIRST_NAME VARCHAR(80), LAST_NAME VARCHAR(80))",
                "CREATE TABLE TT_TS_FB_PAX_SEG_BOOK_DETAIL (ID INT, TICKET_NO VARCHAR(50))",
                "CREATE TABLE TT_TS_FB_SEGMENT_DETAIL (ID INT, AIRLINE_PNR VARCHAR(20), SP_PNR VARCHAR(20))",
                "CREATE TABLE TT_TS_FB_INVOICE_DETAIL (FB_BOOKING_REF_NO VARCHAR(50), INVOICE_NUMBER VARCHAR(50))",
                "CREATE TABLE REFUND_DETAILS (REFUND_ID VARCHAR(45), BOOKING_REF_NO VARCHAR(45))",
                "CREATE TABLE TT_TS_TRANSACTION (ORDER_ID VARCHAR(50), CURRENT_PAYMENT_STATUS INT)",
                "CREATE TABLE TT_USER (USER_ID INT, USER_ALIAS VARCHAR(100), FIRST_NAME VARCHAR(50))",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, STATUS INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(50), INT_CODE INT, VALUE VARCHAR(50))",
                "INSERT INTO TT_ENUM_VALUES VALUES ('PAYMENT_STATUS', 5, 'Payment Settled'), ('PAYMENT_STATUS', 0, 'To be Authorized'),"
                        + " ('AGENT_BOOKING_STATUS', 2, 'Ticketed Document')",
                "INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 2, 1), ('BRN20', 20, 2, 1), ('BRN30', 30, 2, 0),"
                        + " ('AGN11', 11, 3, 1), ('AGN12', 12, 3, 1)",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo', NULL), (20, 'Giza', NULL), (30, 'Closed', NULL), (11, 'Nile', 10),"
                        + " (12, 'Delta', 10)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)",
                "INSERT INTO TT_USER VALUES (7, 'AGN11:agent@a.com', 'Mona'), (8, 'root', 'Root')",
                "INSERT INTO REFUND_DETAILS VALUES ('RF1', 'R1')",
                "INSERT INTO TT_TS_TRANSACTION VALUES ('O1', 5), ('O1', 0), ('O2', 4)")
                .forEach(sql -> jdbc.sql(sql).update());
        order(1, "BRN10", "AGN11", "2026-12-10 10:20:30", 7, "Ahmed Mohamed", "Ali", 2);
        order(2, "BRN10", "AGN12", "2026-12-11 23:59:59", 8, "Ahmedali", "Omar", 3);
        order(3, "BRN10", "null", "2026-12-12 00:00:00", 99, "Sara", "Ali", 2);
        order(4, "BRN20", "null", "2026-12-12 09:00:00", 8, "Dina", "Nour", 2);
        order(5, "BRN30", "null", "2026-12-12 09:00:00", 8, "Eman", "Adel", 2);
        jdbc.sql("UPDATE TT_TS_AGENT_ORDER SET LOCKED_STATUS = 1, LAST_LOCK_ACQUIRED_BY = 7 WHERE ID = 2").update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER VALUES (6, 'O6', 'null', 'BRN10', 0, '2026-12-12 01:00:00', 8, NULL, 0, 0, 0, NULL)")
                .update(); // no client
        UserRepository users = mock(UserRepository.class);
        when(users.findById(any())).thenReturn(Optional.empty());
        SystemSettingService settings = mock(SystemSettingService.class);
        when(settings.getValue(any())).thenReturn(Optional.empty());
        service = new BookingSearchService(new BookingSearchRepository(jdbc), new BranchService(new BranchRepository(jdbc), null, null),
                new EnumValueRepository(jdbc), new OrderLockService(new OrderWorkflowRepository(jdbc), users, settings));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void order(int n, String branch, String agency, String created, int by, String first, String last, int status) {
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER VALUES (?, ?, ?, ?, 0, ?, ?, NULL, 0, 0, 0, NULL)")
                .params(n, "O" + n, agency, branch, created, by).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_CUSTOMER VALUES (?, 1, ?, ?, ?), (?, 2, 'Second', 'Client', 'x@a.com')")
                .params(n, "Client" + n, last, "c" + n + "@a.com", n).update();
        jdbc.sql("INSERT INTO TT_TS_AGENT_ORDER_PRODUCT_REF VALUES (?, 1, 0, ?, ?, 0, 0, 0, NULL, NULL, 0)")
                .params(n, "R" + n, status).update();
        jdbc.sql("INSERT INTO TT_TS_FLIGHT_BOOK VALUES (?, ?, ?)").params(n, "O" + n, "R" + n).update();
        jdbc.sql("INSERT INTO TT_TS_FB_PASSENGER_DETAIL VALUES (?, ?, ?)").params(n, first, last).update();
        jdbc.sql("INSERT INTO TT_TS_FB_PAX_SEG_BOOK_DETAIL VALUES (?, ?), (?, ?)").params(n, "T" + n, n, "T" + n).update();
        jdbc.sql("INSERT INTO TT_TS_FB_SEGMENT_DETAIL VALUES (?, ?, ?)").params(n, "AIR" + n, "GDS" + n).update();
        jdbc.sql("INSERT INTO TT_TS_FB_INVOICE_DETAIL VALUES (?, ?)").params("R" + n, "INV" + n).update();
    }

    /** {@code more}: field name, value, ... */
    private static BookingSearchRequest request(Integer branch, List<Integer> agencies, String from, String to, Object... more) {
        Map<String, Object> f = new HashMap<>();
        for (int i = 0; i < more.length; i += 2) {
            f.put((String) more[i], more[i + 1]);
        }
        return new BookingSearchRequest((Integer) f.get("paymentStatus"), (Integer) f.get("bookingStatus"),
                (String) f.get("refundId"), (String) f.get("paxFirstName"), (String) f.get("paxLastName"),
                (String) f.get("clientName"), (String) f.get("clientEmail"), (String) f.get("invoiceNo"), branch, agencies, from, to,
                (String) f.get("airlinePNR"), (String) f.get("bookingRef"), (String) f.get("ticketNo"), (String) f.get("orderId"));
    }

    private List<String> ids(AdminSessionUser user, BookingSearchRequest request) {
        PaginatedResponse<BookingSearchRow> page = service.search(user, request, 1, 100);
        assertThat(page.total()).isEqualTo(page.payload().size());
        return page.payload().stream().map(BookingSearchRow::orderId).toList();
    }

    private List<String> december(Object... more) {
        return ids(SUPER_ADMIN, request(10, List.of(-11), "12/01/2026", "12/31/2026", more));
    }

    @Test
    void ordersOfTheBranchNewestFirst() {
        BookingSearchRequest all = request(10, List.of(-11), "12/10/2026", "12/12/2026");
        PaginatedResponse<BookingSearchRow> page = service.search(SUPER_ADMIN, all, 1, 2);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.payload()).containsExactly(
                new BookingSearchRow("O3", "Cairo", "", "Client3 Ali", "2026-12-12 00:00:00.0", "", 0, null),
                new BookingSearchRow("O2", "Cairo", "Delta", "Client2 Omar", "2026-12-11 23:59:59.0", "root", 1, "Mona"));
        assertThat(service.search(SUPER_ADMIN, all, 2, 2).payload()).containsExactly(
                new BookingSearchRow("O1", "Cairo", "Nile", "Client1 Ali", "2026-12-10 10:20:30.0", "agent@a.com", 0, null));
        assertThat(service.search(SUPER_ADMIN, all, null, null).payload()).hasSize(3);
    }

    @Test
    void daysAndAgencies() {
        assertThat(ids(SUPER_ADMIN, request(10, null, "12/11/2026", "12/11/2026"))).containsExactly("O2");
        assertThat(ids(SUPER_ADMIN, request(10, List.of(11, 12), "12/01/2026", "12/31/2026"))).containsExactly("O2", "O1");
        assertThat(ids(SUPER_ADMIN, request(10, List.of(999), "12/01/2026", "12/31/2026"))).isEmpty();
        assertThat(ids(SUPER_ADMIN, request(10, null, "12/12/2026", "12/01/2026"))).isEmpty();
    }

    @Test
    void filtersOfTheBookingTab() {
        assertThat(december("bookingStatus", 2)).containsExactly("O3", "O1");
        assertThat(december("paymentStatus", 0)).containsExactly("O1");
        assertThat(december("paymentStatus", 4)).containsExactly("O2");
        assertThat(december("refundId", "RF1")).containsExactly("O1");
        assertThat(december("invoiceNo", " INV2 ")).containsExactly("O2");
        assertThat(december("clientName", "client1 a")).containsExactly("O1");
        assertThat(december("clientName", "%")).isEmpty();
        assertThat(december("clientEmail", "c3@a.com")).containsExactly("O3");
        assertThat(december("paxLastName", "ali")).containsExactly("O3", "O1");
        assertThat(december("paxFirstName", "ahmed")).containsExactly("O1"); // the first word, not "Ahmedali"
        assertThat(december("paxFirstName", "Ahmed", "paxLastName", "Omar")).isEmpty();
        assertThat(december("paxLastName", "Ali", "invoiceNo", "INV1", "paymentStatus", 5)).containsExactly("O1");
    }

    @Test
    void theFlightTabLooksInEveryActiveBranchOfTheUser() {
        assertThat(ids(SUPER_ADMIN, request(null, null, "12/01/2026", "12/31/2026", "orderId", "O4"))).containsExactly("O4");
        assertThat(ids(SUPER_ADMIN, request(10, null, "12/01/2026", "12/31/2026", "bookingRef", "R4"))).containsExactly("O4");
        assertThat(ids(BRANCH_ADMIN, request(null, null, "12/01/2026", "12/31/2026", "bookingRef", "R4"))).isEmpty();
        assertThat(ids(SUPER_ADMIN, request(null, null, "12/01/2026", "12/31/2026", "orderId", "O5"))).isEmpty();
        assertThat(ids(SUPER_ADMIN, request(null, null, "01/01/2026", "01/02/2026", "orderId", "O4"))).isEmpty();
        // passenger, ticket and PNR searches ignore the days
        assertThat(ids(SUPER_ADMIN, request(null, null, "01/01/2026", "01/02/2026", "ticketNo", "T1"))).containsExactly("O1");
        assertThat(ids(SUPER_ADMIN, request(null, null, "01/01/2026", "01/02/2026", "airlinePNR", "AIR2"))).containsExactly("O2");
        assertThat(ids(BRANCH_ADMIN, request(null, null, "01/01/2026", "01/02/2026", "airlinePNR", "GDS3"))).containsExactly("O3");
        assertThat(ids(SUPER_ADMIN, request(null, null, "01/01/2026", "01/02/2026", "ticketNo", "T1", "orderId", "O2"))).isEmpty();
    }

    @Test
    void refusesBadRequestsAndOtherBranches() {
        assertThatThrownBy(() -> service.search(BRANCH_ADMIN, request(20, null, "12/01/2026", "12/31/2026"), 1, 10))
                .isInstanceOf(ForbiddenException.class);
        for (BookingSearchRequest bad : List.of(request(null, null, "12/01/2026", "12/31/2026"), request(10, null, "", "12/31/2026"),
                request(10, null, "02/30/2026", "12/31/2026"), request(10, null, "2026-12-01", "12/31/2026"),
                request(10, null, "12/31/2025", "12/31/2026"))) {
            assertThatThrownBy(() -> service.search(SUPER_ADMIN, bad, 1, 10)).isInstanceOf(BadRequestException.class);
        }
        assertThat(ids(SUPER_ADMIN, request(10, null, "1/1/2026", "12/31/2026"))).hasSize(3);
    }

    @Test
    void statusLists() {
        assertThat(service.paymentStatuses()).containsExactly(new IdName(0, "To be Authorized"), new IdName(5, "Payment Settled"));
        assertThat(service.bookingStatuses()).containsExactly(new IdName(2, "Ticketed Document"));
    }

    @Test
    void locksAndReleases() {
        assertThat(service.lockUnlock(SUPER_ADMIN, "O2", null).locked()).isFalse(); // the agent's lock
        assertThat(jdbc.sql("SELECT LOCKED_STATUS FROM TT_TS_AGENT_ORDER WHERE ID = 2").query(Integer.class).single()).isZero();
        assertThat(service.lockUnlock(BRANCH_ADMIN, "O2", "R2").locked()).isTrue();
        assertThat(jdbc.sql("SELECT LOCKED_STATUS FROM TT_TS_AGENT_BOOKING_REF_LOCK_HIST WHERE ID = 2 ORDER BY LOCK_SEQ")
                .query(Integer.class).list()).containsExactly(0, 1);
    }

    @Test
    void locksOnlyOrdersOfTheUsersBranches() {
        assertThatThrownBy(() -> service.lockUnlock(BRANCH_ADMIN, "O2", null)).isInstanceOf(ConflictException.class); // the agent's
        for (String order : List.of("O4", "O99")) {
            assertThatThrownBy(() -> service.lockUnlock(BRANCH_ADMIN, order, null)).isInstanceOf(NotFoundException.class);
        }
        assertThatThrownBy(() -> service.lockUnlock(SUPER_ADMIN, " ", null)).isInstanceOf(BadRequestException.class);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_ORDER_LOCK_HISTORY").query(Integer.class).single()).isZero();
    }
}
