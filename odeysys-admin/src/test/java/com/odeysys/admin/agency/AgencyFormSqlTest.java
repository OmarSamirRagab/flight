package com.odeysys.admin.agency;

import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository;
import com.odeysys.admin.agency.repository.AgencyDetailsRepository;
import com.odeysys.admin.agency.repository.AgencyFormRepository;
import com.odeysys.admin.agency.repository.AgencyRepository;
import com.odeysys.admin.agency.service.AgencyFiles;
import com.odeysys.admin.agency.service.AgencyFormReader;
import com.odeysys.admin.agency.service.AgencyFormService;
import com.odeysys.admin.agency.service.AgencyMailer;
import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.audit.AuditLog;
import com.odeysys.admin.common.web.RepeatedRequests;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.file.AttachmentStore;
import com.odeysys.common.file.FileLocations;
import com.odeysys.common.file.FileMetadataRepository;
import com.odeysys.common.file.FileStore;
import com.odeysys.common.messaging.repository.MailNotificationRepository;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.security.password.PasswordHistoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Adding and changing an agency, with the JSON of the form, against an in-memory copy of the tables and real files. */
class AgencyFormSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = user(1, 1);
    private static final AdminSessionUser CAIRO_ADMIN = user(6, 6);
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @TempDir
    private Path root;

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private MailService mail;
    private FileStore files;
    private PasswordHistoryService passwordHistory;
    private AgencyFormService service;

    private static AdminSessionUser user(int id, int type) {
        return AdminSessionUser.builder().userId(id).userType(type).userAlias("user" + id).approvalId(50 + id).siteId(1).build();
    }

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=MONTH,YEAR")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_USER (USER_ID INT AUTO_INCREMENT(100) PRIMARY KEY, USER_ALIAS VARCHAR(100) NOT NULL UNIQUE,
                            PASSWORD VARCHAR(255) NOT NULL, TITLE INT, FIRST_NAME VARCHAR(100), MOBILE_NUMBER VARCHAR(50),
                            EMAIL VARCHAR(100), GENDER INT, MARITAL_STATUS INT, USER_TYPE INT, APPROVAL_ID INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, LAST_MODIFIED_PASS_TIME DATETIME, USER_STATUS INT,
                            DISABLE_SIGNIN INT, IMPORT_PNR INT, TRANSFER_PNR INT, USER_SCOPE_TYPE INT)""",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                """
                        CREATE TABLE TT_USER_GROUP (GROUP_ID INT AUTO_INCREMENT(300) PRIMARY KEY, SITE_ID INT NOT NULL,
                            GROUP_NAME VARCHAR(100) NOT NULL, GROUP_LEVEL INT, PARENT_GROUP INT, STATUS INT,
                            CREATION_TIME DATETIME NOT NULL, CREATED_BY INT, LAST_UPDATED_BY INT)""",
                """
                        CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50) PRIMARY KEY, GROUP_ID INT UNIQUE, COUNTRY_ID INT,
                            STATE_ID INT, CITY_ID INT, ADDRESS1 VARCHAR(250), ADDRESS2 VARCHAR(250), ZIP VARCHAR(20),
                            PHONE VARCHAR(50), FAX VARCHAR(250), WEB VARCHAR(100), BRAND VARCHAR(100), CREATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, LAST_UPDATED_BY INT, ORGANIZATION_TYPE INT, STATUS INT,
                            IMPORT_PNR INT, TRANSFER_PNR INT, IS_IATA_AGENCY BOOLEAN, APPROVAL_USER_ID INT, APPROVAL_STATUS INT,
                            APPROVAL_DATE DATETIME, APPROVAL_REMARKS VARCHAR(225), APPROVAL_BY INT, NOTIFICATION_TYPE INT,
                            POS_OBJECT_ID VARCHAR(50), TRANSACTION_ID BIGINT, PI_SEARCH INT, SEARCH_RESULT_LIMIT_IS_ENABLED TINYINT,
                            NATIVE_COMMAND_CONSOLE_IS_ENABLED TINYINT, AUTO_REISSUE_ENABLED TINYINT NOT NULL, AGENCY_LEGAL_TYPE INT,
                            REFUND_ALLOWED INT NOT NULL)""",
                """
                        CREATE TABLE TT_ORG_FIN_DETAIL (ORGANIZATION_ID VARCHAR(50) PRIMARY KEY, IATA_NUMBER VARCHAR(100),
                            INVOICE_GEN_FREQUENCY TINYINT, CREDIT_LIMIT DECIMAL(20,3), TOPUP_AMOUNT_LIMIT VARCHAR(45), CREDIT_TERMS INT,
                            REACHING_PERCENTAGE DECIMAL(10,3), WARNING_PROMT INT, CREDIT_AGENCY INT, ODEYSYS_OS_THRESHOLD INT NOT NULL,
                            CREDIT_LIMIT_BALANCE DECIMAL(20,3), WALLET_AMOUNT DECIMAL(20,3), CREDIT_TERMS_DATE DATETIME,
                            TOPUP_BALANCE DECIMAL(20,3), ODEYSYS_OS DECIMAL(20,3), TOPUP_REVERSE DECIMAL(20,3), IS_BLOCKED TINYINT,
                            LAST_TRANSACTION_ID VARCHAR(50), LAST_TRANSACTION_TYPE INT, CREATED_BY INT NOT NULL, LAST_UPDATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME VARCHAR(45))""",
                """
                        CREATE TABLE TT_ORG_CONTACTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, NAME VARCHAR(250), DESIGNATION INT,
                            EMAIL VARCHAR(50), PHONE VARCHAR(50), IS_AGENCY_OWNER TINYINT, CREATED_BY INT NOT NULL, LAST_UPDATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME VARCHAR(45), PRIMARY KEY (ORGANIZATION_ID, SEQUENCE))""",
                """
                        CREATE TABLE TT_ORG_DOCUMENTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, AGENT_ID INT NOT NULL, NAME VARCHAR(150),
                            DOCUMENT_TYPE INT NOT NULL, DESCRIPTION VARCHAR(255), PATH VARCHAR(255), CONTRACT_START_DATE DATETIME,
                            CONTRACT_END_DATE DATETIME, CREATED_BY INT NOT NULL, LAST_UPDATED_BY INT NOT NULL, CREATION_TIME DATETIME,
                            LAST_MOD_TIME DATETIME, PRIMARY KEY (ORGANIZATION_ID, SEQUENCE))""",
                """
                        CREATE TABLE TT_ORG_SETTLEMENT_ACCOUNTS (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, ACCOUNT_NO VARCHAR(250),
                            ACCOUNT_TYPE INT, ACCOUNT_ENTITY_NAME VARCHAR(50), CREATED_BY INT NOT NULL, LAST_UPDATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME VARCHAR(45))""",
                """
                        CREATE TABLE TT_ORG_CREDIT_LIMIT_SETTINGS (ORGANIZATION_ID VARCHAR(50), SEQUENCE VARCHAR(45), MONTH VARCHAR(2),
                            YEAR INT, AMOUNT BIGINT)""",
                """
                        CREATE TABLE TT_ORG_PAYMENT_OPTION (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PAYMENT_OPTION INT,
                            USAGE_SCOPE INT, SURCHARGE_PERCENT DECIMAL(5,2))""",
                """
                        CREATE TABLE TT_ORG_PRODUCTS_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PRODUCT_ID INT, CREATED_BY INT,
                            LAST_UPDATED_BY INT, CREATION_TIME DATETIME, LAST_MOD_TIME VARCHAR(45))""",
                """
                        CREATE TABLE TT_ORG_PRODUCTS_SUPPLIER_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PRODUCT_ID INT,
                            SUPPLIER_ID INT, DESCRIPTION VARCHAR(100), CREDENTIAL_ID INT, CREATED_BY INT, LAST_UPDATED_BY INT,
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME)""",
                """
                        CREATE TABLE TT_ORG_PCC_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, PCC_CODE_TYPE TINYINT, CREDENTIAL_ID INT,
                            MANAGER_NAME VARCHAR(50), DESCRIPTION VARCHAR(100), SUPPLIER_ID INT)""",
                "CREATE TABLE TT_ORG_TICKET_PCC_MAP (ORGANIZATION_ID VARCHAR(50), SEQUENCE INT, CREDENTIAL_ID INT, SUPPLIER_ID INT)",
                "CREATE TABLE TT_ORG_TKT_AIRLINE_MAP (ORGANIZATION_ID VARCHAR(50))",
                "CREATE TABLE TT_ORG_TKT_AIRPORT_MAP (ORGANIZATION_ID VARCHAR(50))",
                """
                        CREATE TABLE TT_ORG_BLUE_SCREEN_CREDENTIALS (ID INT AUTO_INCREMENT PRIMARY KEY, ORGANIZATION_ID VARCHAR(50),
                            CREDENTIAL_ID INT, CREATED_BY INT, LAST_UPDATED_BY INT, CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME)""",
                """
                        CREATE TABLE TT_ORG_AUTO_REISSUE_CREDENTIALS (ID INT AUTO_INCREMENT PRIMARY KEY, ORGANIZATION_ID VARCHAR(50),
                            CREDENTIAL_ID INT, CREATED_BY INT, CREATION_TIME DATETIME)""",
                "CREATE TABLE AGENCY_SEARCH_RESULT_LIMITS (AGENCY_ID VARCHAR(50) UNIQUE, CATEGORY VARCHAR(1), IS_ENABLED TINYINT)",
                "CREATE TABLE TT_TS_SUPPLIER (SUPPLIER_ID INT, SUPPLIER_NAME VARCHAR(50), STATUS INT, IS_GDS TINYINT)",
                "CREATE TABLE TT_TS_SUPPLIER_CREDENTIAL (CREDENTIAL_ID INT, CREDENTIAL_NAME VARCHAR(45), SUPPLIER_ID INT, STATUS INT)",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT, COUNTRY_NAME VARCHAR(50))",
                "CREATE TABLE TT_STATE (STATE_ID INT, STATE_NAME VARCHAR(50))",
                "CREATE TABLE TT_CITY (CITY_ID INT, CITY_NAME VARCHAR(50))",
                "CREATE TABLE TAB_SEQUENCE_MANAGER (SEQ_ID INT, SEQ_NAME VARCHAR(50), SEQ_VALUE BIGINT)",
                "CREATE TABLE FILE_METADATA (UUID VARCHAR(255), ORIGINAL_FILE_NAME VARCHAR(255), FILE_EXTENSION VARCHAR(10), UPLOAD_TIME DATETIME)",
                "CREATE TABLE TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ATTRIBUTE_ID INT, ATTRIBUTE_NAME VARCHAR(50), CATEGORY_ID INT)",
                "CREATE TABLE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (ATTRIBUTE_ASSIGNMENT_ID INT, CATEGORY_ATTRIBUTE_ID INT)",
                """
                        CREATE TABLE TT_AGENCY_ASSIGNED_ATTRIBUTES (ID INT AUTO_INCREMENT PRIMARY KEY, ATTRIBUTE_ASSIGNMENT_ID INT,
                            AGENCY_ID INT, CATEGORY_ATTRIBUTE_ID INT, CREATED_BY INT)""",
                """
                        CREATE TABLE NDC_AUDIT_LOG (AUDIT_ID INT AUTO_INCREMENT PRIMARY KEY, MODULE INT, ACTION_TYPE INT, USER_ID INT,
                            CHANGES VARCHAR(20000), ACTION_MESSAGE VARCHAR(500))""",
                """
                        CREATE TABLE AUDIT_LOG (ID BIGINT AUTO_INCREMENT PRIMARY KEY, USER_ID INT, DESCRIPTION VARCHAR(255),
                            AUDIT_OPERATION VARCHAR(255), CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, AUDIT_ACTION INT)""",
                """
                        INSERT INTO TT_USER_GROUP VALUES (101, 1, 'Cairo/Main', 2, 0, 0, '2026-01-01', 1, 1),
                            (102, 1, 'Giza', 2, 0, 0, '2026-01-01', 1, 1), (201, 1, 'Alpha', 3, 101, 0, '2026-01-01', 1, 1),
                            (202, 1, 'Beta', 3, 102, 0, '2026-01-01', 1, 1)""",
                """
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, ORGANIZATION_TYPE, STATUS, APPROVAL_STATUS, BRAND,
                            AUTO_REISSUE_ENABLED, REFUND_ALLOWED, ADDRESS1, ZIP, PHONE, APPROVAL_USER_ID)
                        VALUES ('BR1', 101, 2, 1, 1, '0', 0, 1, '', '', '', 0), ('BR2', 102, 2, 1, 1, '0', 0, 1, '', '', '', 0),
                            ('AGN1', 201, 3, 1, 1, 'kept', 0, 1, 'Old street', '11511', '+20-100', 77),
                            ('AGN2', 202, 3, 1, 1, '0', 0, 1, '', '', '', 0)""",
                """
                        INSERT INTO TT_ORG_FIN_DETAIL (ORGANIZATION_ID, CREDIT_LIMIT, CREDIT_TERMS, ODEYSYS_OS_THRESHOLD, CREDIT_LIMIT_BALANCE,
                            WALLET_AMOUNT, CREDIT_TERMS_DATE, TOPUP_BALANCE, ODEYSYS_OS, TOPUP_REVERSE, IS_BLOCKED, CREATED_BY)
                        VALUES ('AGN1', 1000, 30, 5, 700, 750, '2026-01-01', 50, 300, 4, 1, 1)""",
                """
                        INSERT INTO TT_ORG_CONTACTS (ORGANIZATION_ID, SEQUENCE, NAME, EMAIL, PHONE, IS_AGENCY_OWNER, CREATED_BY)
                        VALUES ('AGN1', 1, 'Owner', 'owner@x.com', '+20-200', 1, 1), ('BR1', 1, 'Branch', 'branch@x.com', '19000', 0, 1)""",
                """
                        INSERT INTO TT_ORG_DOCUMENTS (ORGANIZATION_ID, SEQUENCE, AGENT_ID, DOCUMENT_TYPE, PATH, CREATED_BY, LAST_UPDATED_BY)
                        VALUES ('AGN1', 1, 0, 0, '/fstore/org/x/old.pdf', 1, 1), ('AGN1', 2, 0, 1, '/fstore/org/x/logo.png', 1, 1)""",
                "INSERT INTO TT_ORG_TICKET_PCC_MAP VALUES ('AGN1', 1, 501, 1), ('BR1', 1, 501, 1)",
                "INSERT INTO AGENCY_SEARCH_RESULT_LIMITS VALUES ('AGN1', 'B', 1)",
                """
                        INSERT INTO TT_USER (USER_ID, USER_ALIAS, PASSWORD, FIRST_NAME, EMAIL, USER_STATUS, DISABLE_SIGNIN) VALUES
                            (30, 'AGN1:owner@x.com', 'hash', 'Owner', 'owner@x.com', 1, 1),
                            (31, 'AGN1:taken@x.com', 'hash', 'Agent', 'taken@x.com', 1, 1)""",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (101, 6), (201, 30), (201, 31)",
                "INSERT INTO TT_TS_SUPPLIER VALUES (1, 'Galileo', 1, 1), (2, 'SomeAir', 1, 0)",
                """
                        INSERT INTO TT_TS_SUPPLIER_CREDENTIAL VALUES (501, 'PCC A', 1, 1), (502, 'PCC B', 1, 0), (503, 'PCC C', 1, 1),
                            (601, 'Air', 2, 1)""",
                "INSERT INTO TAB_SEQUENCE_MANAGER VALUES (1, 'AGN', 41), (2, 'BRN', 7)",
                "INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES VALUES (3, 'C', 1)",
                "INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS VALUES (13, 3)")
                .forEach(sql -> jdbc.sql(sql).update());

        mail = spy(new MailService(null, mock(MailNotificationRepository.class)));
        doReturn(true).when(mail).sendHtml(any(), any(), any());
        doReturn(true).when(mail).sendHtml(any(), any(), any(), any());
        FileLocations locations = new FileLocations(root.toString(), root.resolve("uploads").toString(), "/fstore/org/");
        FileMetadataRepository metadata = new FileMetadataRepository(jdbc);
        files = new FileStore(locations, metadata);
        AgencyFormRepository repository = new AgencyFormRepository(jdbc);
        AgencyApprovalRepository approvals = new AgencyApprovalRepository(jdbc);
        passwordHistory = mock(PasswordHistoryService.class);
        service = new AgencyFormService(new AgencyFormReader(repository),
                new AgencyFiles(new AttachmentStore(locations, metadata, files)), new AgencyRepository(jdbc),
                new AgencyDetailsRepository(jdbc), approvals, repository, new BCryptPasswordEncoder(4), passwordHistory,
                new AuditLog(jdbc, JsonMapper.builder().build()),
                new AgencyMailer(mail, new AdminProperties("https://admin.example",
                        new AdminProperties.Mail("from@x.com", "19359", "info@x.com"), null, null), approvals),
                mock(RepeatedRequests.class), new TransactionTemplate(new DataSourceTransactionManager(database)));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private String upload(String name) {
        return files.upload(new MockMultipartFile("file", name, null, name.getBytes()));
    }

    /** What the form sends, with some fields replaced; {@code changes} are pairs of old and new text. */
    private static AgencyRequest form(String document, String logo, String... changes) {
        String json = """
                {"branchId": 101, "name": "Nile Tours", "countryId": 20, "cityId": 40, "stateId": 30, "iata": true,
                 "iataNumber": "998", "postOffice": "11511", "companyUrl": "n.example", "faxNumber": null,
                 "phoneNumber": "+20-1001", "address1": "Street", "address2": "Floor", "agencyLegalType": 1,
                 "agencyOwner": {"contactPerson": "Mona", "email": "owner@x.com", "phoneNumber": "+20-1002"},
                 "documents": [{"docId": "DOC", "startDate": "2026-01-01", "endDate": "2027-01-01"}], "logo": {"logoId": "LOGO"},
                 "travelContacts": [{"name": "Sales", "email": "s@x.com", "phoneNumber": "+20-1003"}],
                 "bankAccounts": [{"accountNumber": "EG1", "accountType": 2, "bankName": "Bank"},
                                  {"accountNumber": null, "accountType": null, "bankName": null}],
                 "paymentSetting": {"invoiceGeneration": 1, "creditLimit": 1000, "topUpLimit": 200.5, "outstandingThreshold": 5,
                    "targetDates": [{"target": 9000, "month": 12, "year": 2026}], "creditTerm": 30, "reachingPercentage": null,
                    "warningPrompt": null, "creditAgency": null, "paymentOptionIds": [1, 14, 16], "bookingPaymentOptionIds": [1, 14],
                    "topUpPaymentOptionIds": [14, 16], "paymentOptionSurcharges": [{"paymentOptionId": 14, "surchargePercent": 2.5},
                        {"paymentOptionId": 1, "surchargePercent": 50}]},
                 "productAccessDetails": [
                    {"status": 1, "checked": true, "supplierId": 1, "credentialId": 501, "description": "gds",
                     "airlineSupplierCredential": {"credentialIds": [501, 503], "managerName": "Boss", "description": "pcc"}},
                    {"status": 1, "checked": true, "supplierId": 2, "credentialId": 601, "description": null,
                     "airlineSupplierCredential": {}}],
                 "blueScreenCredentials": [{"credentialId": 501}], "reissueCredentials": [], "autoReissueEnabled": false,
                 "productIds": [1, 3], "importPNROption": true, "transferPnrOption": null, "refundAllowed": true,
                 "nativeCommandEnabled": false, "searchResultLimitIsEnabled": false, "remarks": "note", "approvalStatus": null}"""
                .replace("DOC", document).replace("LOGO", logo);
        for (int i = 0; i < changes.length; i += 2) {
            assertThat(json).contains(changes[i]);
            json = json.replace(changes[i], changes[i + 1]);
        }
        return JSON.readValue(json, AgencyRequest.class);
    }

    private AgencyRequest newAgency(String... changes) {
        return form(upload("contract.PDF"), upload("logo.png"), changes);
    }

    /** The stored agency sent back, as the edit form does. */
    private static AgencyRequest edited(int approvalStatus, String... changes) {
        String[] all = new String[changes.length + 4];
        System.arraycopy(new String[]{"\"approvalStatus\": null", "\"approvalStatus\": " + approvalStatus, "Nile Tours", "Alpha"},
                0, all, 0, 4);
        System.arraycopy(changes, 0, all, 4, changes.length);
        return form("/fstore/org/x/old.pdf", "/fstore/org/x/logo.png", all);
    }

    private Map<String, Object> row(String table, String column, Object value) {
        return jdbc.sql("SELECT * FROM " + table + " WHERE " + column + " = ?").param(value).query().singleRow();
    }

    private List<Map<String, Object>> rows(String table, String code) {
        return jdbc.sql("SELECT * FROM " + table + " WHERE ORGANIZATION_ID = ?").param(code).query().listOfRows();
    }

    private static void assertAmount(Map<String, Object> row, String column, String expected) {
        assertThat((BigDecimal) row.get(column)).isEqualByComparingTo(expected);
    }

    // ---------------------------------------------------------------- add

    @Test
    void addsAnAgencyThatWaitsForApproval() {
        service.add(CAIRO_ADMIN, newAgency(), "key");

        Map<String, Object> group = row("TT_USER_GROUP", "GROUP_NAME", "Nile Tours");
        assertThat(group).containsEntry("PARENT_GROUP", 101).containsEntry("GROUP_LEVEL", 3).containsEntry("CREATED_BY", 6);
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN42")).containsEntry("GROUP_ID", group.get("GROUP_ID"))
                .containsEntry("ORGANIZATION_TYPE", 3).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_USER_ID", 56).containsEntry("ADDRESS1", "Street").containsEntry("ZIP", "11511")
                .containsEntry("PHONE", "+20-1001").containsEntry("WEB", "n.example").containsEntry("IS_IATA_AGENCY", true)
                .containsEntry("IMPORT_PNR", 1).containsEntry("TRANSFER_PNR", 0).containsEntry("AGENCY_LEGAL_TYPE", 1)
                .containsEntry("REFUND_ALLOWED", 1).containsEntry("SEARCH_RESULT_LIMIT_IS_ENABLED", 0);
        assertThat(row("TAB_SEQUENCE_MANAGER", "SEQ_NAME", "AGN")).containsEntry("SEQ_VALUE", 42L);
        assertThat(row("AGENCY_SEARCH_RESULT_LIMITS", "AGENCY_ID", "AGN42")).containsEntry("CATEGORY", "A").containsEntry("IS_ENABLED", 0);

        Map<String, Object> wallet = row("TT_ORG_FIN_DETAIL", "ORGANIZATION_ID", "AGN42");
        assertAmount(wallet, "CREDIT_LIMIT", "1000");
        assertAmount(wallet, "CREDIT_LIMIT_BALANCE", "1000");
        assertAmount(wallet, "WALLET_AMOUNT", "1000");
        assertAmount(wallet, "TOPUP_BALANCE", "0");
        assertThat(wallet).containsEntry("TOPUP_AMOUNT_LIMIT", "200.5").containsEntry("IS_BLOCKED", 0).containsEntry("IATA_NUMBER", "998");

        assertThat(rows("TT_ORG_CONTACTS", "AGN42")).extracting("EMAIL", "PHONE", "IS_AGENCY_OWNER", "DESIGNATION")
                .containsExactly(tuple("owner@x.com", "+20-1002", 1, null),
                        tuple("s@x.com", "+20-1003", 0, 0));
        assertThat(rows("TT_ORG_SETTLEMENT_ACCOUNTS", "AGN42")).singleElement().extracting("ACCOUNT_NO").isEqualTo("EG1");
        assertThat(rows("TT_ORG_CREDIT_LIMIT_SETTINGS", "AGN42")).singleElement()
                .satisfies(target -> assertThat(target).containsEntry("AMOUNT", 9000L).containsEntry("MONTH", "12"));
        assertThat(rows("TT_ORG_PAYMENT_OPTION", "AGN42")).extracting("PAYMENT_OPTION", "USAGE_SCOPE", "SURCHARGE_PERCENT")
                .containsExactly(tuple(1, 1, null),
                        tuple(14, 3, new BigDecimal("2.50")),
                        tuple(16, 2, null));
        assertThat(rows("TT_ORG_PRODUCTS_MAP", "AGN42")).extracting("PRODUCT_ID").containsExactly(1, 3);
        assertThat(rows("TT_ORG_PRODUCTS_SUPPLIER_MAP", "AGN42")).extracting("SUPPLIER_ID", "CREDENTIAL_ID", "DESCRIPTION")
                .containsExactly(tuple(1, 501, "gds"), tuple(2, 601, ""));
        assertThat(rows("TT_ORG_PCC_MAP", "AGN42")).extracting("CREDENTIAL_ID", "PCC_CODE_TYPE", "SUPPLIER_ID", "MANAGER_NAME")
                .containsExactly(tuple(501, 0, 1, "Boss"), tuple(501, 1, 1, "Boss"),
                        tuple(503, 0, 1, "Boss"), tuple(503, 1, 1, "Boss"));
        assertThat(rows("TT_ORG_BLUE_SCREEN_CREDENTIALS", "AGN42")).extracting("CREDENTIAL_ID").containsExactly(501);
    }

    @Test
    void createsTheOwnersLoginAndTellsThem() {
        service.add(SUPER_ADMIN, newAgency(), null);

        Map<String, Object> owner = row("TT_USER", "USER_ALIAS", "AGN42:owner@x.com");
        assertThat(owner).containsEntry("USER_TYPE", 3).containsEntry("USER_STATUS", 0).containsEntry("DISABLE_SIGNIN", 0)
                .containsEntry("FIRST_NAME", "Mona").containsEntry("MOBILE_NUMBER", "+20-1002").containsEntry("APPROVAL_ID", 0);
        int agencyId = (Integer) row("TT_USER_GROUP", "GROUP_NAME", "Nile Tours").get("GROUP_ID");
        assertThat(row("TT_GROUP_USER_MAPPING", "USER_ID", owner.get("USER_ID"))).containsEntry("GROUP_ID", agencyId);

        ArgumentCaptor<String> password = ArgumentCaptor.forClass(String.class);
        verify(passwordHistory).record(eq((Integer) owner.get("USER_ID")), password.capture());
        assertThat(new BCryptPasswordEncoder().matches(password.getValue(), (String) owner.get("PASSWORD"))).isTrue();
        verify(mail).sendHtml(eq("New User Creation for Odeysys Travel Portal"), contains("User Name:Nile Tours"),
                eq(List.of("owner@x.com")), eq(List.of("info@x.com")));
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mail).sendHtml(eq("User Credentials for Portal Login"), body.capture(), eq(List.of("owner@x.com")));
        assertThat(body.getValue()).contains("AGN42", HtmlUtils.htmlEscape(password.getValue()));
        ArgumentCaptor<MailService.Notification> kept = ArgumentCaptor.forClass(MailService.Notification.class);
        verify(mail, times(2)).record(kept.capture());
        assertThat(kept.getAllValues()).allSatisfy(copy -> assertThat(copy.text()).doesNotContain(password.getValue())
                .doesNotContain("xxx"));

        assertThat(row("NDC_AUDIT_LOG", "ACTION_TYPE", 1)).containsEntry("CHANGES", "{\"code\":\"AGN42\"}")
                .containsEntry("ACTION_MESSAGE", "User user1 created new Agency ID: " + agencyId + " with name Nile Tours");
        assertThat(jdbc.sql("SELECT DESCRIPTION FROM AUDIT_LOG WHERE AUDIT_ACTION = 1 ORDER BY ID").query(String.class).list())
                .contains("user1 insert new groupName for AGENCY : " + agencyId + " with value Nile Tours").hasSize(4);
    }

    @Test
    void storesTheFilesWithoutReplacingOthers() throws Exception {
        service.add(SUPER_ADMIN, form(upload("a.png"), upload("a.png")), null);
        LocalDate today = LocalDate.now();
        String directory = "/fstore/org/Cairo_Main/%d/%02d/Nile Tours/".formatted(today.getYear(), today.getMonthValue());
        List<Map<String, Object>> stored = rows("TT_ORG_DOCUMENTS", "AGN42");
        assertThat(stored).extracting("DOCUMENT_TYPE").containsExactly(0, 1);
        assertThat(stored.get(0)).containsEntry("PATH", directory + "a.png").containsEntry("NAME", "a.png");
        assertThat((String) stored.get(1).get("PATH")).startsWith(directory + "a-").endsWith(".png");
        for (Map<String, Object> file : stored) {
            assertThat(Files.exists(root.resolve(((String) file.get("PATH")).substring(1)))).isTrue();
        }
    }

    @Test
    void refusesAnIncompleteNewAgency() {
        for (String[] change : List.of(new String[]{"\"cityId\": 40", "\"cityId\": 0"},
                new String[]{"\"Nile Tours\"", "\" \""}, new String[]{"\"address1\": \"Street\"", "\"address1\": null"},
                new String[]{"\"endDate\": \"2027-01-01\"", "\"endDate\": null"}, new String[]{"\"email\": \"s@x.com\"", "\"email\": \"\""},
                new String[]{"\"creditLimit\": 1000", "\"creditLimit\": null"}, new String[]{"\"managerName\": \"Boss\"", "\"managerName\": \"\""})) {
            assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency(change), null)).isInstanceOf(BadRequestException.class)
                    .hasMessage("Please Complete The Required Input Fields");
        }
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("+20-1003", "201003"), null)).hasMessageContaining("phone number");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("s@x.com", "s@"), null)).hasMessageContaining("valid email");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("\"surchargePercent\": 2.5", "\"surchargePercent\": 10.1"), null))
                .hasMessageContaining("bank charge");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("\"creditLimit\": 1000", "\"creditLimit\": -1"), null))
                .hasMessageContaining("negative");
        assertNothingAdded();
    }

    private void assertNothingAdded() {
        assertThat(jdbc.sql("SELECT COUNT(*) FROM TT_USER_GROUP").query(Integer.class).single()).isEqualTo(4);
        verify(mail, never()).sendHtml(any(), any(), any());
    }

    @Test
    void refusesWrongFilesBranchesAndNames() {
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, form(upload("a.xls"), upload("a.png")), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("pdf, doc");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, form(upload("a.pdf"), upload("a.pdf")), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("gif, png");
        // a path is only accepted from the agency that has the file
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, form("/fstore/org/x/old.pdf", upload("a.png")), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.add(CAIRO_ADMIN, newAgency("\"branchId\": 101", "\"branchId\": 102"), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("branches");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("\"branchId\": 101", "\"branchId\": 201"), null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("Nile Tours", "Alpha"), null)).isInstanceOf(ConflictException.class);
        assertNothingAdded();
    }

    @Test
    void keepsNothingWhenTheDatabaseRefuses() {
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency("\"bankName\": \"Bank\"", "\"bankName\": \"" + "x".repeat(51) + "\""), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("could not be saved");
        assertNothingAdded();
        assertThat(rows("TT_ORGANIZATION", "AGN42")).isEmpty();
    }

    // ---------------------------------------------------------------- auto reissue

    private static String[] reissue(String accounts) {
        return new String[]{"\"reissueCredentials\": []", "\"reissueCredentials\": " + accounts,
                "\"autoReissueEnabled\": false", "\"autoReissueEnabled\": true"};
    }

    @Test
    void checksTheAutoReissueAccounts() {
        Map.of("[]", "at least one", "[{\"credentialId\": 501}, {\"credentialId\": 501}]", "duplicates", "[{}]", "must have an ID",
                        "[{\"credentialId\": 502}]", "exist and be active", "[{\"credentialId\": 601}]", "does not support")
                .forEach((accounts, message) -> assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency(reissue(accounts)), null))
                        .isInstanceOf(BadRequestException.class).hasMessageContaining(message));
        String[] unmapped = {"[501, 503]", "[501]", "\"reissueCredentials\": []", "\"reissueCredentials\": [{\"credentialId\": 503}]",
                "\"autoReissueEnabled\": false", "\"autoReissueEnabled\": true"};
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, newAgency(unmapped), null)).hasMessageContaining("must be mapped");

        service.add(SUPER_ADMIN, newAgency(reissue("[{\"credentialId\": 503}]")), null);
        assertThat(rows("TT_ORG_AUTO_REISSUE_CREDENTIALS", "AGN42")).extracting("CREDENTIAL_ID").containsExactly(503);
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN42")).containsEntry("AUTO_REISSUE_ENABLED", 1);
    }

    // ---------------------------------------------------------------- change

    @Test
    void savesAnApprovedAgency() {
        service.update(CAIRO_ADMIN, 201, edited(1));

        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN1")).containsEntry("STATUS", 1).containsEntry("APPROVAL_STATUS", 1)
                .containsEntry("APPROVAL_BY", 6).containsEntry("APPROVAL_REMARKS", "note").containsEntry("APPROVAL_USER_ID", 77)
                .containsEntry("ADDRESS1", "Street").containsEntry("BRAND", "kept").containsEntry("POS_OBJECT_ID", "AGN1");
        assertThat(row("TT_USER", "USER_ID", 30)).containsEntry("FIRST_NAME", "Mona").containsEntry("MOBILE_NUMBER", "+20-1002")
                .containsEntry("USER_STATUS", 1).containsEntry("DISABLE_SIGNIN", 1).containsEntry("PASSWORD", "hash");
        assertThat(rows("TT_ORG_DOCUMENTS", "AGN1")).extracting("PATH")
                .containsExactly("/fstore/org/x/old.pdf", "/fstore/org/x/logo.png");
        assertThat(rows("TT_ORG_CONTACTS", "AGN1")).hasSize(2);
        assertThat(rows("TT_ORG_TICKET_PCC_MAP", "AGN1")).isEmpty();
        assertThat(rows("TT_ORG_TICKET_PCC_MAP", "BR1")).hasSize(1);
        assertThat(row("AGENCY_SEARCH_RESULT_LIMITS", "AGENCY_ID", "AGN1")).containsEntry("IS_ENABLED", 0).containsEntry("CATEGORY", "B");
        assertThat(row("TT_AGENCY_ASSIGNED_ATTRIBUTES", "AGENCY_ID", 201)).containsEntry("CATEGORY_ATTRIBUTE_ID", 3);
        assertThat(jdbc.sql("SELECT ACTION_TYPE FROM NDC_AUDIT_LOG ORDER BY AUDIT_ID").query(Integer.class).list()).containsExactly(2, 5);
        assertThat((String) row("NDC_AUDIT_LOG", "ACTION_TYPE", 2).get("CHANGES")).startsWith("{\"Edit\":{\"current\":")
                .contains("Old street", "\"old\":");
        assertThat(jdbc.sql("SELECT DESCRIPTION FROM AUDIT_LOG ORDER BY ID").query(String.class).list())
                .containsExactly("user6 update address for AGENCY : 201 from Old street to Street",
                        "user6 update phone for AGENCY : 201 from +20-100 to +20-1001");
        verify(mail, never()).sendHtml(any(), any(), any(), any());
    }

    @Test
    void closesAnAgencyThatIsPendingOrRejected() {
        service.update(SUPER_ADMIN, 201, edited(0));
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN1")).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 0)
                .containsEntry("APPROVAL_DATE", null).containsEntry("APPROVAL_USER_ID", 0);
        assertThat(row("TT_USER", "USER_ID", 30)).containsEntry("USER_STATUS", 0).containsEntry("DISABLE_SIGNIN", 0);
        verify(mail, never()).sendHtml(any(), any(), any(), any());

        service.update(SUPER_ADMIN, 201, edited(2));
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN1")).containsEntry("STATUS", 0).containsEntry("APPROVAL_STATUS", 2);
        verify(mail).sendHtml(contains("Agency Alpha Rejected"), any(), eq(List.of("owner@x.com")), eq(List.of("info@x.com")));
    }

    @Test
    void keepsTheBalancesUnlessTheLimitChanges() {
        service.update(SUPER_ADMIN, 201, edited(1));
        Map<String, Object> wallet = row("TT_ORG_FIN_DETAIL", "ORGANIZATION_ID", "AGN1");
        assertAmount(wallet, "CREDIT_LIMIT_BALANCE", "700");
        assertAmount(wallet, "WALLET_AMOUNT", "750");
        assertAmount(wallet, "ODEYSYS_OS", "300");
        // the terms had passed: they start again, which opens the wallet
        LocalDateTime due = jdbc.sql("SELECT CREDIT_TERMS_DATE FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN1'")
                .query(LocalDateTime.class).single();
        assertThat(due.toLocalDate()).isEqualTo(LocalDate.now().plusDays(30));
        assertThat(wallet).containsEntry("IS_BLOCKED", 0).containsEntry("LAST_TRANSACTION_TYPE", 6);

        service.update(SUPER_ADMIN, 201, edited(1, "\"creditLimit\": 1000", "\"creditLimit\": 200", "\"creditTerm\": 30", "\"creditTerm\": 10"));
        wallet = row("TT_ORG_FIN_DETAIL", "ORGANIZATION_ID", "AGN1");
        assertAmount(wallet, "CREDIT_LIMIT", "200");
        assertAmount(wallet, "CREDIT_LIMIT_BALANCE", "-100");
        assertAmount(wallet, "WALLET_AMOUNT", "-50");
        assertAmount(wallet, "TOPUP_BALANCE", "50");
        assertAmount(wallet, "TOPUP_REVERSE", "4");
        assertThat(jdbc.sql("SELECT CREDIT_TERMS_DATE FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN1'")
                .query(LocalDateTime.class).single()).isEqualTo(due.plusDays(10));
    }

    @Test
    void blocksAWalletThatOwesTooMuchAfterTheTerms() {
        jdbc.sql("UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = 0").update();
        String[] noTerms = {"\"creditTerm\": 30", "\"creditTerm\": 0"};
        service.update(SUPER_ADMIN, 201, edited(1, noTerms));
        assertThat(row("TT_ORG_FIN_DETAIL", "ORGANIZATION_ID", "AGN1")).containsEntry("IS_BLOCKED", 1);
        // 300 is owed, which a threshold of 300 allows
        service.update(SUPER_ADMIN, 201, edited(1, noTerms[0], noTerms[1], "\"outstandingThreshold\": 5", "\"outstandingThreshold\": 300"));
        assertThat(row("TT_ORG_FIN_DETAIL", "ORGANIZATION_ID", "AGN1")).containsEntry("IS_BLOCKED", 0)
                .containsEntry("ODEYSYS_OS_THRESHOLD", 300);
    }

    @Test
    void theOwnersLoginFollowsTheirEmail() {
        AgencyRequest renamed = edited(1, "owner@x.com", "new@x.com");
        assertThatThrownBy(() -> service.update(CAIRO_ADMIN, 201, renamed)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.update(SUPER_ADMIN, 201, edited(1, "owner@x.com", "taken@x.com")))
                .isInstanceOf(ConflictException.class);
        assertThat(row("TT_USER", "USER_ID", 30)).containsEntry("USER_ALIAS", "AGN1:owner@x.com");

        service.update(SUPER_ADMIN, 201, renamed);
        assertThat(row("TT_USER", "USER_ID", 30)).containsEntry("USER_ALIAS", "AGN1:new@x.com").containsEntry("EMAIL", "new@x.com");
        assertThat(rows("TT_ORG_CONTACTS", "AGN1")).extracting("EMAIL").containsExactly("new@x.com", "s@x.com");
    }

    @Test
    void keepsReissueAccountsWhileAutoReissueIsOff() {
        service.update(SUPER_ADMIN, 201, edited(1, reissue("[{\"credentialId\": 501}]")));
        service.update(SUPER_ADMIN, 201, edited(1));
        assertThat(rows("TT_ORG_AUTO_REISSUE_CREDENTIALS", "AGN1")).extracting("CREDENTIAL_ID").containsExactly(501);
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN1")).containsEntry("AUTO_REISSUE_ENABLED", 0);
    }

    @Test
    void refusesWrongChanges() {
        assertThatThrownBy(() -> service.update(CAIRO_ADMIN, 202, edited(1))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.update(SUPER_ADMIN, 101, edited(1))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.update(SUPER_ADMIN, 201, edited(3))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(CAIRO_ADMIN, 201, edited(1, "\"branchId\": 101", "\"branchId\": 102")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(SUPER_ADMIN, 201, edited(1, "\"Alpha\"", "\"Beta\"", "\"branchId\": 101", "\"branchId\": 102")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.update(SUPER_ADMIN, 201, edited(1, "/fstore/org/x/old.pdf", "/fstore/org/other.pdf")))
                .isInstanceOf(BadRequestException.class);
        assertThat(row("TT_ORGANIZATION", "ORGANIZATION_ID", "AGN1")).containsEntry("ADDRESS1", "Old street");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM NDC_AUDIT_LOG").query(Integer.class).single()).isZero();
        verify(passwordHistory, never()).record(anyInt(), any());
    }
}
