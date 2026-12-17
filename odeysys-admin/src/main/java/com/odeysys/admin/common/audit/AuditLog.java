package com.odeysys.admin.common.audit;

import com.odeysys.admin.auth.model.AdminSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code NDC_AUDIT_LOG}: who changed what. Call it in the transaction of the change. */
@Repository
@RequiredArgsConstructor
public class AuditLog {

    private static final int OLD_LOG_NEW = 1;
    private static final int OLD_LOG_CHANGED = 2;
    private static final int OLD_LOG_APPROVED = 6;
    private static final int OLD_LOG_REJECTED = 7;
    private static final int OLD_LOG_DESCRIPTION_LENGTH = 255;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    /** The thing that was changed, as named in the message. */
    public record Subject(AuditModule module, int id, String name) {
    }

    /** {@code CHANGES} is <code>{"&lt;action&gt;": value}</code>. */
    public void record(AdminSessionUser user, AuditAction action, Subject subject, Object value) {
        insert(user, action, subject, Map.of(action.getLabel(), value));
    }

    /** {@code CHANGES} is <code>{"current": ..., "old": ...}</code>. */
    public void recordEdit(AdminSessionUser user, Subject subject, Object current, Object old) {
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("current", current);
        changes.put("old", old);
        insert(user, AuditAction.EDIT, subject, changes);
    }

    /** {@code CHANGES} is <code>{"code": ...}</code>. */
    public void recordNewCode(AdminSessionUser user, Subject subject, String code) {
        insert(user, AuditAction.NEW, subject, Map.of("code", code));
    }

    /** One field of something new ({@code oldValue} null) or changed, in the older {@code AUDIT_LOG}. */
    public void recordFieldInOldLog(AdminSessionUser user, String type, int id, String field, String oldValue,
                                    String newValue) {
        String description = oldValue == null
                ? "%s insert new %s for %s : %s with value %s".formatted(user.getUserAlias(), field, type, id, newValue)
                : "%s update %s for %s : %s from %s to %s".formatted(user.getUserAlias(), field, type, id, oldValue, newValue);
        insertInOldLog(user, field, oldValue == null ? OLD_LOG_NEW : OLD_LOG_CHANGED, description);
    }

    /** The older {@code AUDIT_LOG}, which legacy writes as well for approvals. */
    public void recordApprovalInOldLog(AdminSessionUser user, boolean approved, String type, int id, String name) {
        insertInOldLog(user, "ApprovalStatus", approved ? OLD_LOG_APPROVED : OLD_LOG_REJECTED,
                "%s %s %s : ID %s with Name %s".formatted(user.getUserAlias(), approved ? "approve" : "reject", type, id, name));
    }

    private void insertInOldLog(AdminSessionUser user, String operation, int action, String description) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        INSERT INTO AUDIT_LOG (USER_ID, DESCRIPTION, AUDIT_OPERATION, AUDIT_ACTION, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .param(user.getUserId())
                .param(description.substring(0, Math.min(description.length(), OLD_LOG_DESCRIPTION_LENGTH)))
                .param(operation).param(action).param(now).param(now)
                .update();
    }

    private void insert(AdminSessionUser user, AuditAction action, Subject subject, Map<String, Object> changes) {
        String message = "User %s %s %s ID: %s with name %s".formatted(user.getUserAlias(), action.getVerb(),
                subject.module().getLabel(), subject.id(), subject.name());
        jdbc.sql("INSERT INTO NDC_AUDIT_LOG (MODULE, ACTION_TYPE, USER_ID, CHANGES, ACTION_MESSAGE) VALUES (?, ?, ?, ?, ?)")
                .param(subject.module().getCode()).param(action.getCode()).param(user.getUserId())
                .param(json.writeValueAsString(changes)).param(message)
                .update();
    }
}
