package com.odeysys.admin.staff.model;

import java.util.List;
import java.util.Map;

/** {@code TT_USER.USER_TYPE} values the staff rules use. */
public final class UserType {

    public static final int SUPER_ADMIN = 1;
    public static final int STAFF_USER = 4;
    public static final int BRANCH_ADMIN = 6;
    public static final int MIDOFFICE_ADMIN = 7;
    public static final int MIDOFFICE_STAFF = 8;

    /** Types whose users get a fixed role; that role is not offered in the role drop-down. */
    public static final Map<Integer, String> FIXED_ROLES = Map.of(
            BRANCH_ADMIN, "BranchAdminRole",
            MIDOFFICE_ADMIN, "MidofficeAdminRole",
            MIDOFFICE_STAFF, "MidofficeStaffRole");

    /** Every type a staff member can have. */
    public static final List<Integer> STAFF_TYPES = List.of(STAFF_USER, BRANCH_ADMIN, MIDOFFICE_ADMIN, MIDOFFICE_STAFF);

    private UserType() {
    }

    /** The types a logged-in user may give a new staff member; the first one is the default. */
    public static List<Integer> grantableBy(int creatorType) {
        return switch (creatorType) {
            case SUPER_ADMIN -> STAFF_TYPES;
            case MIDOFFICE_ADMIN -> List.of(MIDOFFICE_STAFF);
            default -> List.of(STAFF_USER);
        };
    }
}
