package com.odeysys.admin.common.audit;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** {@code TT_ENUM_VALUES} {@code NDC_AUDIT_LOG_ACTION_TYPE} with the legacy message; add an action when it is needed. */
@Getter
@RequiredArgsConstructor
public enum AuditAction {
    NEW(1, "New", "created new"),
    EDIT(2, "Edit", "updated"),
    ACTIVATE(3, "Activate", "activated"),
    DEACTIVATE(4, "Deactivate", "deactivated"),
    APPROVE(5, "Approve", "approved"),
    REJECT(6, "Reject", "rejected"),
    UNLOCK(12, "Unlock", "Unlocked");

    private final int code;
    /** Key of the new value in the {@code CHANGES} JSON. */
    private final String label;
    private final String verb;
}
