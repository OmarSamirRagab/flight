package com.odeysys.admin.registration;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.registration.dto.RegistrationRow;
import com.odeysys.admin.registration.dto.RegistrationSearch;
import com.odeysys.admin.registration.dto.RegistrationStatusRequest;
import com.odeysys.admin.registration.repository.RegistrationRequestRepository;
import com.odeysys.admin.registration.service.RegistrationRequestService;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The registration requests and their SQL, run for real against an in-memory copy of the table. */
class RegistrationRequestSqlTest {

    private static final AdminSessionUser USER = AdminSessionUser.builder().userId(6).userType(6).build();

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private RegistrationRequestService service;

    @BeforeEach
    void createTable() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_AGENCY_REGISTER (REGISTRATION_ID INT PRIMARY KEY, COMPANY_NAME VARCHAR(100), NAME VARCHAR(100),
                            EMAIL VARCHAR(49), PHONE_CODE VARCHAR(10), CONTACT_NO VARCHAR(45), PHONE_CODE_ONE VARCHAR(10),
                            PHONE_NO_ONE VARCHAR(15), COUNTRY_ID INT, STATE_ID INT, CITY_ID INT, PO_BOX INT, FAX_NO INT,
                            ADDRESS_ONE VARCHAR(500), ADDRESS_TWO VARCHAR(500), COMPNAY_URL VARCHAR(100), REMARKS VARCHAR(500),
                            STATUS INT, CREATION_TIME DATETIME, LAST_UPDATED_BY INT, LAST_MOD_TIME DATETIME)""",
                """
                        INSERT INTO TT_AGENCY_REGISTER VALUES
                            (1, 'Nile', 'Adam', 'a@x.com', '+20', '1001', '+971', '2002', 20, 30, 40, 11511, NULL, 'Street', 'Floor',
                                'n.example', 'old', 0, '2026-01-31 10:00:00', NULL, NULL),
                            (2, 'Delta', 'Zaki', 'z@x.com', NULL, '-', NULL, '', NULL, NULL, NULL, NULL, 5, NULL, NULL, NULL, NULL, 0,
                                '2026-02-01 00:00:00', NULL, NULL),
                            (3, 'Red Sea', 'Adam', 'r@x.com', '', '3', 'null', '4', 20, 30, 40, 1, 1, '', '', '', 'done', 2,
                                '2026-01-31 00:00:00', NULL, NULL)""")
                .forEach(sql -> jdbc.sql(sql).update());
        service = new RegistrationRequestService(new RegistrationRequestRepository(jdbc));
    }

    @AfterEach
    void dropTable() {
        database.shutdown();
    }

    private List<Integer> ids(String agency, String contact, String date, String email, int status) {
        return service.search(new RegistrationSearch(agency, contact, date, email, status), null, null).payload().stream()
                .map(RegistrationRow::id).toList();
    }

    @Test
    void searches() {
        assertThat(ids(null, null, null, null, 0)).containsExactly(2, 1);
        assertThat(ids("", " ", "", null, -1)).containsExactly(2, 3, 1);
        assertThat(ids(" ile", "Ad", null, "a@", 0)).containsExactly(1);
        assertThat(ids("%", null, null, null, -1)).isEmpty();
        assertThat(ids(null, null, "01/31/2026", null, -1)).as("not the next midnight").containsExactly(3, 1);
        assertThat(service.search(new RegistrationSearch(null, null, null, null, -1), 2, 2)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).containsExactly(
                    new RegistrationRow(1, "1001", "Nile", "Adam", "2026-01-31 10:00:00.0", "a@x.com", "old", 0));
        });
        for (String date : List.of("2026-01-31", "02/30/2026", "x")) {
            assertThatThrownBy(() -> ids(null, null, date, null, 0)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void startsTheAgencyForm() {
        AgencyDetails form = service.get(1);
        assertThat(List.of(form.name(), form.countryId(), form.stateId(), form.cityId(), form.postOffice(), form.faxNumber(),
                form.companyUrl(), form.address1(), form.address2(), form.remarks(), form.registrationRequestStatus()))
                .containsExactly("Nile", 20, 30, 40, "11511", "", "n.example", "Street", "Floor", "old", 0);
        assertThat(form.phoneNumber()).as("the code of the agency, not of the contact").isEqualTo("+971-2002");
        assertThat(form.agencyOwner()).isEqualTo(new AgencyDetails.Owner("Adam", "a@x.com", "+20-1001"));
        assertThat(form.branchId()).isNull();
        assertThat(form.suppliers()).isNull();

        AgencyDetails bare = service.get(2);
        assertThat(bare.phoneNumber()).isEmpty();
        assertThat(bare.agencyOwner().phoneNumber()).isEmpty();
        assertThat(bare.countryId()).isNull();
        assertThat(service.get(3).phoneNumber()).isEqualTo("4");
        assertThatThrownBy(() -> service.get(9)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void changesTheStatus() {
        service.updateStatus(USER, 1, new RegistrationStatusRequest("no papers", 3));
        assertThat(stored(1)).containsEntry("STATUS", 3).containsEntry("REMARKS", "no papers").containsEntry("LAST_UPDATED_BY", 6);
        service.updateStatus(USER, 1, new RegistrationStatusRequest("ignored", 2));
        assertThat(stored(1)).containsEntry("STATUS", 2).containsEntry("REMARKS", "no papers");
        service.updateStatus(USER, 2, new RegistrationStatusRequest(null, 1));
        assertThat(stored(2)).containsEntry("STATUS", 1).containsEntry("REMARKS", null);
        assertThat(stored(2).get("LAST_MOD_TIME")).isNotNull();
    }

    @Test
    void anApprovedRequestStaysApproved() {
        assertThatThrownBy(() -> service.updateStatus(USER, 3, new RegistrationStatusRequest("x", 3))).isInstanceOf(ConflictException.class);
        service.updateStatus(USER, 3, new RegistrationStatusRequest(null, 2));
        assertThat(stored(3)).containsEntry("STATUS", 2).containsEntry("REMARKS", "done").containsEntry("LAST_UPDATED_BY", null);
        assertThatThrownBy(() -> service.updateStatus(USER, 9, new RegistrationStatusRequest(null, 1))).isInstanceOf(NotFoundException.class);
    }

    private Map<String, Object> stored(int id) {
        return jdbc.sql("SELECT * FROM TT_AGENCY_REGISTER WHERE REGISTRATION_ID = ?").param(id).query().singleRow();
    }
}
