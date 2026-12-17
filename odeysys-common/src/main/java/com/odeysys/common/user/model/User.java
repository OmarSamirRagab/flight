package com.odeysys.common.user.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A row of {@code TT_USER} (agents and admin users). Only the columns used so far are mapped; add more as
 * features are ported (the legacy mapping is {@code com.tt.nc.user.model.User}).
 */
@Entity
@Table(name = "TT_USER")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    public static final int STATUS_ACTIVE = 1;
    public static final int TYPE_AGENT = 3;

    @Id
    @Column(name = "USER_ID", nullable = false)
    private Integer userId;

    /** {@code AGENCYCODE:email}, the login key. */
    @Column(name = "USER_ALIAS")
    private String userAlias;

    /** BCrypt hash. */
    @Column(name = "PASSWORD")
    private String password;

    @Column(name = "TITLE")
    private int title;

    @Column(name = "FIRST_NAME")
    private String firstName;

    @Column(name = "MIDDLE_NAME")
    private String middleName;

    @Column(name = "LAST_NAME")
    private String lastName;

    /** {@code <phoneCode>-<number>}. */
    @Column(name = "MOBILE_NUMBER")
    private String mobileNo;

    @Column(name = "EMAIL")
    private String email;

    /** 3 = agent (portal user). */
    @Column(name = "USER_TYPE")
    private int userType;

    /** 1 = active, 0 = inactive. */
    @Column(name = "USER_STATUS")
    private int userStatus;

    /** 0 = sign-in disabled. */
    @Column(name = "DISABLE_SIGNIN")
    private int disableSignIn;

    @Column(name = "APPROVAL_ID")
    private Integer approvalId;

    /** 1 = the user may import PNRs. */
    @Column(name = "IMPORT_PNR")
    private Integer importPnr;

    /** Admin login ignores users with scope type 1 (nullable column). */
    @Column(name = "USER_SCOPE_TYPE")
    private Integer userScopeType;

    @Column(name = "LAST_MOD_TIME")
    private LocalDateTime lastModifiedDate;

    /** Changes whenever the password changes; a session created before that change is no longer valid. */
    @Column(name = "LAST_MODIFIED_PASS_TIME")
    private LocalDateTime lastModifiedPassTime;

    public boolean isActive() {
        return userStatus == STATUS_ACTIVE;
    }

    /** "first middle last", built exactly like legacy (a null part prints as "null", as the old concat did). */
    public String legacyFullName() {
        return firstName + " " + middleName + " " + lastName;
    }
}
