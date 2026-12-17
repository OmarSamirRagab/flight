package com.odeysys.admin.agency;

import com.odeysys.admin.agency.dto.AgencyDetails;
import com.odeysys.admin.agency.dto.AgencyDetails.BankAccount;
import com.odeysys.admin.agency.dto.AgencyDetails.CredentialId;
import com.odeysys.admin.agency.dto.AgencyDetails.Document;
import com.odeysys.admin.agency.dto.AgencyDetails.Logo;
import com.odeysys.admin.agency.dto.AgencyDetails.Owner;
import com.odeysys.admin.agency.dto.AgencyDetails.TravelContact;
import com.odeysys.admin.agency.dto.AgencyFinance.Surcharge;
import com.odeysys.admin.agency.dto.AgencyFinance.TargetDate;
import com.odeysys.admin.agency.dto.AgencySupplier;
import com.odeysys.admin.agency.dto.AgencySupplier.Credential;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.service.AgencyDetailsService;
import com.odeysys.admin.agency.service.BranchSuppliers;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.branch.dto.BranchContact;
import com.odeysys.admin.branch.dto.BranchDetails;
import com.odeysys.admin.branch.repository.BranchRepository;
import com.odeysys.admin.branch.service.BranchService;
import com.odeysys.common.error.exception.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** One agency as the form shows it, read for real from an in-memory copy of the tables. */
class AgencyDetailsSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = user(1, 1);

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private AgencyDetailsService service;
    private BranchService branches;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).userAlias("user" + id).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE"
                        + ";NON_KEYWORDS=MONTH,YEAR")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT PRIMARY KEY, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, ORGANIZATION_TYPE INT, COUNTRY_ID INT,
                            STATE_ID INT, CITY_ID INT, IS_IATA_AGENCY BIT(1), ZIP VARCHAR(20), WEB VARCHAR(100), FAX VARCHAR(250),
                            PHONE VARCHAR(50), ADDRESS1 VARCHAR(250), ADDRESS2 VARCHAR(250), SEARCH_RESULT_LIMIT_IS_ENABLED TINYINT(1),
                            NATIVE_COMMAND_CONSOLE_IS_ENABLED TINYINT(1), AUTO_REISSUE_ENABLED TINYINT(1), IMPORT_PNR INT,
                            TRANSFER_PNR INT, STATUS INT, APPROVAL_STATUS INT, APPROVAL_REMARKS VARCHAR(225), AGENCY_LEGAL_TYPE INT,
                            REFUND_ALLOWED INT)""",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT, COUNTRY_NAME VARCHAR(50))",
                "CREATE TABLE TT_STATE (STATE_ID INT, STATE_NAME VARCHAR(50))",
                "CREATE TABLE TT_CITY (CITY_ID INT, CITY_NAME VARCHAR(50))",
                "CREATE TABLE AGENCY_SEARCH_RESULT_LIMITS (AGENCY_ID VARCHAR(50), CATEGORY VARCHAR(1))",
                """
                        CREATE TABLE TT_ORG_FIN_DETAIL (ORGANIZATION_ID VARCHAR(50), IATA_NUMBER VARCHAR(100), INVOICE_GEN_FREQUENCY TINYINT,
                            CREDIT_LIMIT DECIMAL(20,3), TOPUP_AMOUNT_LIMIT VARCHAR(45), CREDIT_TERMS INT, REACHING_PERCENTAGE DECIMAL(10,3),
                            WARNING_PROMT INT, ODEYSYS_OS_THRESHOLD INT, CREDIT_AGENCY INT)""",
                """
                        CREATE TABLE TT_ORG_CONTACTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, NAME VARCHAR(250), EMAIL VARCHAR(50),
                            PHONE VARCHAR(50), IS_AGENCY_OWNER TINYINT)""",
                """
                        CREATE TABLE TT_ORG_DOCUMENTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, DOCUMENT_TYPE INT, PATH VARCHAR(255),
                            CONTRACT_START_DATE DATETIME, CONTRACT_END_DATE DATETIME)""",
                """
                        CREATE TABLE TT_ORG_SETTLEMENT_ACCOUNTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, ACCOUNT_NO VARCHAR(250),
                            ACCOUNT_TYPE INT, ACCOUNT_ENTITY_NAME VARCHAR(50))""",
                "CREATE TABLE TT_ORG_CREDIT_LIMIT_SETTINGS (ORGANIZATION_ID VARCHAR(50), MONTH VARCHAR(2), YEAR INT, AMOUNT BIGINT)",
                """
                        CREATE TABLE TT_ORG_PAYMENT_OPTION (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PAYMENT_OPTION INT, USAGE_SCOPE INT,
                            SURCHARGE_PERCENT DECIMAL(5,2))""",
                "CREATE TABLE TT_ORG_PRODUCTS_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PRODUCT_ID INT)",
                "CREATE TABLE TT_ORG_BLUE_SCREEN_CREDENTIALS (ID INT, ORGANIZATION_ID VARCHAR(50), CREDENTIAL_ID INT)",
                "CREATE TABLE TT_ORG_AUTO_REISSUE_CREDENTIALS (ORGANIZATION_ID VARCHAR(50), CREDENTIAL_ID INT)",
                "CREATE TABLE TT_TS_SUPPLIER (SUPPLIER_ID INT, SUPPLIER_NAME VARCHAR(50), STATUS INT)",
                "CREATE TABLE TT_TS_SUPPLIER_CREDENTIAL (CREDENTIAL_ID INT, CREDENTIAL_NAME VARCHAR(45), SUPPLIER_ID INT, STATUS INT)",
                """
                        CREATE TABLE TT_ORG_PRODUCTS_SUPPLIER_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PRODUCT_ID INT,
                            SUPPLIER_ID INT, DESCRIPTION VARCHAR(100), CREDENTIAL_ID INT)""",
                """
                        CREATE TABLE TT_ORG_PCC_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PCC_CODE_TYPE TINYINT, CREDENTIAL_ID INT,
                            MANAGER_NAME VARCHAR(50), DESCRIPTION VARCHAR(100), SUPPLIER_ID INT)""",
                "CREATE TABLE TT_ORG_TICKET_PCC_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, CREDENTIAL_ID INT, SUPPLIER_ID INT)",
                "INSERT INTO TT_USER_GROUP VALUES (101, 'Cairo', 0), (102, 'Giza', 0), (201, 'Alpha', 101), (202, 'Bare', 102)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (101, 6)",
                """
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, ORGANIZATION_TYPE, COUNTRY_ID, STATE_ID, CITY_ID,
                            IS_IATA_AGENCY, ZIP, WEB, FAX, PHONE, ADDRESS1, ADDRESS2, SEARCH_RESULT_LIMIT_IS_ENABLED,
                            NATIVE_COMMAND_CONSOLE_IS_ENABLED, AUTO_REISSUE_ENABLED, IMPORT_PNR, TRANSFER_PNR, STATUS, APPROVAL_STATUS,
                            APPROVAL_REMARKS, AGENCY_LEGAL_TYPE, REFUND_ALLOWED)
                        VALUES ('AGN1', 201, 3, 20, 30, 40, 1, '11511', 'a.example', '5', '+20-100', 'Street', 'Floor', 1, 0, 1, 1, 0, 1, 1,
                            'fine', 2, 1)""",
                """
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, ORGANIZATION_TYPE)
                        VALUES ('BR1', 101, 2), ('BR2', 102, 2), ('AGN2', 202, 3)""",
                "INSERT INTO TT_COUNTRY VALUES (20, 'Egypt')",
                "INSERT INTO TT_STATE VALUES (30, 'Cairo State')",
                "INSERT INTO TT_CITY VALUES (40, 'Cairo City')",
                "INSERT INTO AGENCY_SEARCH_RESULT_LIMITS VALUES ('AGN1', 'B')",
                "INSERT INTO TT_ORG_FIN_DETAIL VALUES ('AGN1', '9988', 1, 1500.5, '200.0', 30, 80, 1, 5, 1)",
                """
                        INSERT INTO TT_ORG_CONTACTS VALUES ('AGN1', 2, 'Travel', 't@x.com', '-300', 0),
                            ('AGN1', 1, 'Owner', 'o@x.com', '+20-200', 1)""",
                """
                        INSERT INTO TT_ORG_DOCUMENTS VALUES ('AGN1', 1, 0, '/docs/a.pdf', '2026-01-31', NULL),
                            ('AGN1', 2, 1, '/docs/logo.png', NULL, NULL)""",
                "INSERT INTO TT_ORG_SETTLEMENT_ACCOUNTS VALUES ('AGN1', 1, 'EG1', 2, 'Bank')",
                "INSERT INTO TT_ORG_CREDIT_LIMIT_SETTINGS VALUES ('AGN1', '12', 2026, 9000), ('AGN1', '', 2025, NULL)",
                """
                        INSERT INTO TT_ORG_PAYMENT_OPTION VALUES ('AGN1', 1, 14, 1, 2.5), ('AGN1', 2, 16, 2, NULL), ('AGN1', 3, 5, 3, 1),
                            ('AGN1', 4, 6, NULL, NULL)""",
                "INSERT INTO TT_ORG_PRODUCTS_MAP VALUES ('AGN1', 1, 1), ('AGN1', 2, 3), ('BR1', 1, 2)",
                "INSERT INTO TT_ORG_BLUE_SCREEN_CREDENTIALS VALUES (1, 'AGN1', 501)",
                "INSERT INTO TT_TS_SUPPLIER VALUES (1, 'Galileo', 1), (2, 'SomeAir', 1), (3, 'Off', 0)",
                """
                        INSERT INTO TT_TS_SUPPLIER_CREDENTIAL VALUES (501, 'PCC A', 1, 1), (502, 'PCC B', 1, 0), (503, 'PCC C', 1, 1),
                            (601, 'Air', 2, 1), (701, 'Off', 3, 1)""",
                """
                        INSERT INTO TT_ORG_PRODUCTS_SUPPLIER_MAP VALUES ('BR1', 1, 1, 1, 'gds', 0), ('BR1', 2, 1, 2, 'air', 601),
                            ('BR1', 3, 1, 3, NULL, 701), ('BR1', 4, 2, 9, NULL, 1), ('AGN1', 1, 1, 1, NULL, 0), ('AGN1', 2, 1, 2, NULL, 601)""",
                """
                        INSERT INTO TT_ORG_PCC_MAP VALUES ('BR1', 1, 0, 501, NULL, 'branch', 1), ('BR1', 2, 1, 501, 'x', 'x', 1),
                            ('BR1', 3, 0, 502, 'Boss', NULL, 1), ('AGN1', 1, 0, 501, 'Mona', 'ours', 1)""",
                "INSERT INTO TT_ORG_TICKET_PCC_MAP VALUES ('BR1', 1, 501, 1), ('BR1', 2, 503, 1), ('BR1', 3, 503, 1)",
                "INSERT INTO TT_ORG_AUTO_REISSUE_CREDENTIALS VALUES ('AGN1', 501), ('AGN1', 502), ('AGN1', 601)")
                .forEach(sql -> jdbc.sql(sql).update());
        AgencyDetailsRepository organizations = new AgencyDetailsRepository(jdbc);
        BranchSuppliers suppliers = new BranchSuppliers(organizations);
        service = new AgencyDetailsService(organizations, suppliers);
        branches = new BranchService(new BranchRepository(jdbc), organizations, suppliers);
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    @Test
    void readsTheAgency() {
        AgencyDetails agency = service.get(user(6, 6), 201);
        assertThat(List.of(agency.name(), agency.code(), agency.branchId(), agency.branchName(), agency.branchCode(),
                agency.countryName(), agency.stateName(), agency.cityName(), agency.iataNumber(), agency.postOffice(),
                agency.companyUrl(), agency.faxNumber(), agency.phoneNumber(), agency.address1(), agency.address2(),
                agency.remarks(), agency.agencyCategory())).containsExactly("Alpha", "AGN1", 101, "Cairo", "BR1", "Egypt",
                "Cairo State", "Cairo City", "9988", "11511", "a.example", "5", "+20-100", "Street", "Floor", "fine", "B");
        assertThat(List.of(agency.iata(), agency.searchResultLimitIsEnabled(), agency.nativeCommandEnabled(),
                agency.autoReissueEnabled(), agency.importPNROption(), agency.transferPnrOption(), agency.refundAllowed()))
                .containsExactly(true, true, false, true, true, false, true);
        assertThat(agency.agencyOwner()).isEqualTo(new Owner("Owner", "o@x.com", "+20-200"));
        assertThat(agency.travelContacts()).containsExactly(new TravelContact("Travel", "t@x.com", "300"));
        assertThat(agency.documents()).containsExactly(new Document("/docs/a.pdf", "2026-01-31 00:00:00.0", ""));
        assertThat(agency.logo()).isEqualTo(new Logo("/docs/logo.png"));
        assertThat(agency.bankAccounts()).containsExactly(new BankAccount("EG1", 2, "Bank"));
        assertThat(agency.productIds()).containsExactly(1, 3);
        assertThat(agency.blueScreenCredentials()).containsExactly(new CredentialId(501));
    }

    @Test
    void readsThePaymentSettings() {
        var payment = service.get(SUPER_ADMIN, 201).paymentSetting();
        assertThat(payment.creditLimit()).hasToString("1500.500");
        assertThat(payment.topUpLimit()).hasToString("200.000");
        assertThat(payment.creditAgency()).isTrue();
        assertThat(payment.targetDates()).containsExactly(new TargetDate(null, null, 2025), new TargetDate(9000L, 12, 2026));
        assertThat(payment.paymentOptionIds()).containsExactly(14, 16, 5, 6);
        assertThat(payment.bookingPaymentOptionIds()).containsExactly(14, 5, 6);
        assertThat(payment.topUpPaymentOptionIds()).containsExactly(16, 5, 6);
        assertThat(payment.paymentOptionSurcharges()).containsExactly(new Surcharge(14, 2.5));
    }

    @Test
    void offersTheSuppliersOfTheBranch() {
        assertThat(service.get(SUPER_ADMIN, 201).suppliers()).containsExactly(
                new AgencySupplier(1, "Galileo", "GDS", "gds", 1, List.of(501), List.of(
                        new Credential(501, "PCC A", 1, "S", "Mona", "ours", false, true),
                        new Credential(502, "PCC B", 0, "S", "Boss", "", false, true),
                        new Credential(503, "PCC C", 1, "T", null, null, false, true)), false, true),
                new AgencySupplier(2, "SomeAir", "OTHER", "air", 1, List.of(), List.of(
                        new Credential(601, "Air", 1, null, null, null, false, false)), false, true),
                new AgencySupplier(3, "Off", "OTHER", null, 0, List.of(), List.of(
                        new Credential(701, "Off", 1, null, null, null, false, false)), false, false));
    }

    @Test
    void offersTheSuppliersOfTheBranchToANewAgency() {
        assertThat(branches.suppliers(user(6, 6), "BR1")).containsExactly(
                new AgencySupplier(1, "Galileo", "GDS", "gds", 1, null, List.of(
                        new Credential(501, "PCC A", 1, "S", "", "branch", false, true),
                        new Credential(502, "PCC B", 0, "S", "Boss", "", false, true),
                        new Credential(503, "PCC C", 1, "T", null, null, false, true)), false, true),
                new AgencySupplier(2, "SomeAir", "OTHER", "air", 1, null, List.of(
                        new Credential(601, "Air", 1, null, null, null, false, false)), false, true),
                new AgencySupplier(3, "Off", "OTHER", null, 0, null, List.of(
                        new Credential(701, "Off", 1, null, null, null, false, false)), false, false));
        jdbc.sql("UPDATE TT_TS_SUPPLIER_CREDENTIAL SET STATUS = 0 WHERE CREDENTIAL_ID = 601").update();
        assertThat(branches.suppliers(SUPER_ADMIN, "BR1")).extracting(AgencySupplier::checked).containsExactly(true, false, false);
        assertThat(branches.suppliers(SUPER_ADMIN, "BR2")).isEmpty();
    }

    @Test
    void readsABranchAndItsContacts() {
        jdbc.sql("UPDATE TT_ORGANIZATION SET COUNTRY_ID = 20, CITY_ID = 40, APPROVAL_STATUS = 1 WHERE ORGANIZATION_ID = 'BR1'").update();
        jdbc.sql("INSERT INTO TT_ORG_CONTACTS VALUES ('BR1', 1, 'Desk', 'd@x.com', '+20-300', NULL)").update();
        assertThat(branches.get(user(6, 6), 101))
                .isEqualTo(new BranchDetails(101, "BR1", "Cairo", 20, "Egypt", "Cairo City", 1));
        assertThat(branches.get(SUPER_ADMIN, 102)).isEqualTo(new BranchDetails(102, "BR2", "Giza", null, null, null, null));
        assertThat(branches.contacts(user(6, 6), "BR1")).containsExactly(new BranchContact("Desk", "d@x.com", "+20-300"));
        assertThat(branches.contacts(SUPER_ADMIN, "BR2")).isEmpty();
    }

    @Test
    void refusesOtherBranches() {
        AdminSessionUser cairo = user(6, 6);
        assertThatThrownBy(() -> branches.get(cairo, 102)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> branches.contacts(cairo, "BR2")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> branches.suppliers(cairo, "BR2")).isInstanceOf(NotFoundException.class);
        // an agency is not a branch
        assertThatThrownBy(() -> branches.get(SUPER_ADMIN, 201)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> branches.contacts(SUPER_ADMIN, "AGN1")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void leavesOutReissueAccountsThatAreNoLongerValidButKeepsTheRows() {
        // 502 is inactive, SomeAir cannot reissue
        assertThat(service.get(SUPER_ADMIN, 201).reissueCredentials()).containsExactly(new CredentialId(501));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM TT_ORG_AUTO_REISSUE_CREDENTIALS").query(Integer.class).single()).isEqualTo(3);
    }

    @Test
    void anAgencyWithAlmostNothing() {
        AgencyDetails agency = service.get(SUPER_ADMIN, 202);
        assertThat(agency.paymentSetting()).isNull();
        assertThat(agency.agencyOwner()).isNull();
        assertThat(agency.logo()).isNull();
        assertThat(agency.phoneNumber()).isEmpty();
        assertThat(agency.iataNumber()).isEmpty();
        assertThat(agency.suppliers()).isEmpty();
    }

    @Test
    void namesTheFieldsLikeLegacy() {
        String json = JsonMapper.builder().build().writeValueAsString(service.get(SUPER_ADMIN, 201));
        assertThat(json).contains("\"importPNROption\":true", "\"refundAllowed\":true", "\"checked\":true",
                "\"availableInBranch\":false", "\"autoReissueAllowed\":true", "\"registrationRequestStatus\":null",
                "\"blueScreenCredentials\":[{\"credentialId\":501}]", "\"iata\":true");
    }

    @Test
    void refusesOtherBranchesAndOrganizations() {
        assertThatThrownBy(() -> service.get(user(6, 6), 202)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.get(SUPER_ADMIN, 101)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.get(SUPER_ADMIN, 9)).isInstanceOf(NotFoundException.class);
    }
}
