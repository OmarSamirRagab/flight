package com.odeysys.admin.common.audit;

import com.odeysys.admin.auth.model.AdminSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/** {@code NDC_AUDIT_LOG}: who changed what. Call it in the transaction of the change. */
@Repository
@RequiredArgsConstructor
public class AuditLog {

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

    private void insert(AdminSessionUser user, AuditAction action, Subject subject, Map<String, Object> changes) {
        String message = "User %s %s %s ID: %s with name %s".formatted(user.getUserAlias(), action.getVerb(),
                subject.module().getLabel(), subject.id(), subject.name());
        jdbc.sql("INSERT INTO NDC_AUDIT_LOG (MODULE, ACTION_TYPE, USER_ID, CHANGES, ACTION_MESSAGE) VALUES (?, ?, ?, ?, ?)")
                .param(subject.module().getCode()).param(action.getCode()).param(user.getUserId())
                .param(json.writeValueAsString(changes)).param(message)
                .update();
    }
}
