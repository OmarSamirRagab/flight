package com.odeysys.common.nativecommand;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Who may use the command console, with which credentials, and the commands it refuses. Read-only. */
@Repository
@RequiredArgsConstructor
public class NativeCommandRepository {

    private final JdbcClient jdbc;

    /** Legacy {@code IdNameDto}. */
    public record CredentialOption(Integer id, String name) {}

    /** Legacy {@code GET_SUPPLIER_CRED_BY_ORG_AND_SUPPLIER_PORTAL}: the console credentials of an agency. */
    public List<CredentialOption> credentials(String organizationId) {
        return jdbc.sql("""
                        SELECT B.CREDENTIAL_ID, C.CREDENTIAL_NAME FROM TT_ORG_BLUE_SCREEN_CREDENTIALS B
                        JOIN TT_TS_SUPPLIER_CREDENTIAL C ON C.CREDENTIAL_ID = B.CREDENTIAL_ID
                        JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_ID = C.SUPPLIER_ID
                        WHERE B.ORGANIZATION_ID = ? AND S.STATUS = 1 AND C.STATUS = 1""")
                .param(organizationId)
                .query((rs, i) -> new CredentialOption(rs.getInt(1), rs.getString(2)))
                .list();
    }

    /**
     * Legacy {@code IS_RESTRICTED_COMMAND} and {@code IS_EXCLUDED_AGENCY_FOR_COMMAND}: the command equals or starts with
     * an active restricted pattern of the portal, and the agency is not excepted from any such pattern.
     */
    public boolean isRestricted(String command, String organizationId) {
        return jdbc.sql("""
                        SELECT COUNT(DISTINCT R.COMMAND_ID) > 0 AND COUNT(X.COMMAND_ID) = 0
                        FROM TT_TS_BLUE_SCREEN_RESTRICTED_COMMANDS R
                        LEFT JOIN TT_TS_BLUE_SCREEN_RESTRICTED_COMMANDS_EXCLUDED_AGENCIES X
                             ON X.COMMAND_ID = R.COMMAND_ID AND X.ORGANIZATION_ID = :org
                        WHERE R.STATUS = 1 AND R.RESTRICTED_USER_TYPE IN (1, 3)
                          AND ((R.COMMAND_MATCH_TYPE = 1 AND UPPER(R.COMMAND_PATTERN) = UPPER(:command))
                            OR (R.COMMAND_MATCH_TYPE = 2 AND UPPER(:command) LIKE CONCAT(UPPER(R.COMMAND_PATTERN), '%')))""")
                .param("org", organizationId).param("command", command)
                .query((rs, i) -> rs.getBoolean(1))
                .single();
    }
}
