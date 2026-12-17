package com.odeysys.admin.common.audit;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** {@code TT_ENUM_VALUES} {@code NDC_AUDIT_LOG_MODULE}; add a module when its feature is ported. */
@Getter
@RequiredArgsConstructor
public enum AuditModule {
    AGENCY(16, "Agency"),
    STAFF(17, "Staff"),
    AGENT(18, "AgentInformation");

    private final int code;
    private final String label;
}
