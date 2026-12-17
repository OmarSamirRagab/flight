package com.odeysys.admin.report;

import com.odeysys.admin.report.dto.ReleasedPnrRow;
import com.odeysys.admin.report.dto.SyncPnrRequest;
import com.odeysys.admin.report.dto.SyncPnrRow;
import com.odeysys.admin.report.repository.ReleasedPnrRepository;
import com.odeysys.admin.report.repository.SyncPnrRepository;
import com.odeysys.admin.report.service.ReleasedPnrService;
import com.odeysys.admin.report.service.SyncPnrService;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.web.PaginatedResponse;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.odeysys.admin.report.StatementSqlTest.cells;
import static com.odeysys.admin.report.StatementSqlTest.workbook;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The sync PNR and released PNR reports with their SQL, run for real against an in-memory copy of the tables. */
class PnrReportSqlTest {

    private EmbeddedDatabase database;
    private SyncPnrService syncs;
    private ReleasedPnrService releases;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        JdbcClient jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_FB_SYNC_PNR_HISTORY (ID INT, ORDER_ID VARCHAR(50), FB_BOOKING_REF_NO VARCHAR(50),
                            SYNC_COUNT INT, SP_PNR VARCHAR(50), SYNC_DATE_TIME DATETIME, SYNC_PCC_ID INT, SYNC_BY INT,
                            FB_RECORD_DATA TEXT, REMARKS VARCHAR(500))""",
                """
                        CREATE TABLE TT_TS_RELEASED_PNR_DETAILS (CONTENT_ID INT, SUPPLIER_PNR VARCHAR(50), USERNAME VARCHAR(100),
                            SUPPLIER_NAME VARCHAR(50), ORDER_ID VARCHAR(50), FB_BOOKING_REF_NO VARCHAR(50), SERVICE_TYPE VARCHAR(50),
                            BRANCH_GROUP_ID INT, AGENCY_GROUP_ID INT, RELEASED_TIME DATETIME)""",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100), LAST_NAME VARCHAR(100))",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100))",
                "INSERT INTO TT_USER VALUES (50, 'Sara', 'Ali'), (51, 'Omar', NULL)",
                "INSERT INTO TT_USER_GROUP VALUES (10, 'Cairo'), (11, 'Nile')",
                """
                        INSERT INTO TT_TS_FB_SYNC_PNR_HISTORY VALUES
                        (1, 'ORD1', 'FB1', 2, 'PNR1', '2026-01-10 09:05:11', 7, 50, '{}', 'r'),
                        (2, 'ORD2', 'FB2', NULL, 'PNR2', '2026-01-12 10:00:00', NULL, 51, NULL, NULL),
                        (3, 'ORD3', 'FB3', 1, 'PNR3', '2026-01-11 10:00:00', 7, 99, NULL, NULL),
                        (4, 'ORD4', 'FB4', 1, 'PNR4', '2026-02-11 10:00:00', 7, 50, NULL, NULL)""",
                """
                        INSERT INTO TT_TS_RELEASED_PNR_DETAILS VALUES
                        (1, 'SP1', 'sara', 'Amadeus', 'ORD1', 'FB1', 'Flight', 10, 11, '2026-01-10 14:03:22'),
                        (2, 'SP2', 'omar', 'Sabre', 'ORD2', 'FB2', 'Flight', 10, NULL, '2026-01-12 08:00:00'),
                        (3, 'SP3', 'omar', 'Sabre', 'ORD3', 'FB3', 'Flight', 99, NULL, '2026-01-11 08:00:00'),
                        (4, 'SP4', 'omar', 'Sabre', 'ORD4', 'FB4', 'Flight', 10, NULL, '2026-03-11 08:00:00')""")
                .forEach(sql -> jdbc.sql(sql).update());
        syncs = new SyncPnrService(new SyncPnrRepository(jdbc));
        releases = new ReleasedPnrService(new ReleasedPnrRepository(jdbc),
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static SyncPnrRequest january(String orderId, String bookingRef) {
        return new SyncPnrRequest("2026-01-01", "2026-01-31", orderId, bookingRef);
    }

    @Test
    void listsTheSyncsNewestFirst() {
        PaginatedResponse<SyncPnrRow> page = syncs.search(january(null, null), 1, 10);
        // sync 3: its user is gone; sync 4: after the dates
        assertThat(page.payload()).containsExactly(
                new SyncPnrRow("ORD2", "FB2", null, "PNR2", "2026-01-12 10:00:00.0", null, "Omar "),
                new SyncPnrRow("ORD1", "FB1", 2, "PNR1", "2026-01-10 09:05:11.0", 7, "Sara Ali"));
        assertThat(page.total()).isEqualTo(2);
        assertThat(syncs.search(january(null, null), 2, 1).payload()).extracting(SyncPnrRow::orderId).containsExactly("ORD1");
        assertThat(syncs.search(january(null, null), null, null).payload()).hasSize(2);
        assertThat(syncs.search(january("ORD1", null), 1, 10).payload()).extracting(SyncPnrRow::orderId).containsExactly("ORD1");
        assertThat(syncs.search(january(null, "FB2"), 1, 10).total()).isEqualTo(1);
    }

    @Test
    void writesTheSyncSpreadsheet() throws Exception {
        Sheet sheet = workbook(syncs.excel(january(null, null))).getSheet("Sync. PNR Report");
        assertThat(cells(sheet.getRow(0)).getFirst()).isEqualTo(" Sync. PNR Report ");
        assertThat(cells(sheet.getRow(2))).containsExactly("Order ID", "FB Booking Ref ID", "Sync. Count", "SP. PNR",
                "Sync. Date", "Sync. PCC Id", "User", "FB Record Data");
        assertThat(cells(sheet.getRow(4))).containsExactly("ORD1", "FB1", "2.0", "PNR1", "2026-01-10 09:05:11.0", "7.0",
                "Sara Ali", "{}", "");
        assertThat(cells(sheet.getRow(3)).get(2)).isEmpty();

        Sheet empty = workbook(syncs.excel(new SyncPnrRequest("2025-01-01", "2025-01-31", null, null)))
                .getSheet("Sync. PNR Report");
        assertThat(empty.getRow(2)).isNull();
    }

    @Test
    void listsTheReleasedPnrsNewestFirst() {
        PaginatedResponse<ReleasedPnrRow> page = releases.search("2026-01-01", "2026-01-31", null, null, 0, 0);
        assertThat(page.payload()).containsExactly(
                new ReleasedPnrRow("omar", "ORD2", "FB2", "Sabre", "SP2", "Cairo", "", "Flight", "2026-01-12 08:00:00.0"),
                new ReleasedPnrRow("sara", "ORD1", "FB1", "Amadeus", "SP1", "Cairo", "Nile", "Flight", "2026-01-10 14:03:22.0"));
        assertThat(page.total()).isEqualTo(2);
        assertThat(releases.search("2026-01-01", "2026-01-31", null, null, 2, 1).payload())
                .extracting(ReleasedPnrRow::orderId).containsExactly("ORD1");
        assertThat(releases.search("01-01-2026", "31-01-2026", "ORD1", null, 1, 10).payload())
                .extracting(ReleasedPnrRow::orderId).containsExactly("ORD1");
        assertThat(releases.search("2026-01-01", "2026-01-31", null, "FB2", 1, 10).total()).isEqualTo(1);
        assertThat(releases.search("2026-01-31", "2026-01-01", null, null, 1, 10).total()).isZero();
        assertThat(releases.search("2026-01-11", "2026-03-12", null, null, 1, 10).total()).isEqualTo(2);
        assertThatThrownBy(() -> releases.search("2026-01-11", "2026-03-13", null, null, 1, 10))
                .isInstanceOf(ConflictException.class).hasMessage(ReleasedPnrService.RANGE_TOO_LONG);
        assertThatThrownBy(() -> releases.search("2026/01/11", "2026-01-13", null, null, 1, 10))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void writesTheReleasedPnrSpreadsheet() throws Exception {
        Sheet sheet = workbook(releases.excel("2026-01-01", "2026-01-31", null, null)).getSheet("Released Pnr History");
        assertThat(cells(sheet.getRow(0))).containsExactly("Released Pnr History2026-12-17", "");
        assertThat(sheet.getRow(0).getCell(0)).isNull();
        assertThat(cells(sheet.getRow(2))).containsExactly("Username", "Order ID", "FB Booking Ref ID", "Supplier Name",
                "Supplier PNR", "Branch Name", "Agency Name", "Service Type", "Released Time");
        assertThat(cells(sheet.getRow(4))).containsExactly("sara", "ORD1", "FB1", "Amadeus", "SP1", "Cairo", "Nile", "Flight",
                "2026-01-10 14:03:22.0");
        assertThat(sheet.getRow(5)).isNull();

        Sheet empty = workbook(releases.excel("2025-01-01", "2025-01-31", null, null)).getSheet("Released Pnr History");
        assertThat(cells(empty.getRow(2)).getFirst()).isEqualTo("Username");
        assertThat(empty.getRow(3)).isNull();
    }
}
