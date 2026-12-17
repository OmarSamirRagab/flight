package com.odeysys.admin.role.dto;

import lombok.experimental.UtilityClass;

/** Rule of a role name, as on legacy {@code RoleModal}. */
@UtilityClass
class RoleName {

    static final String PATTERN = "^[a-zA-Z]+(\\s+[a-zA-Z]+)*$";
    static final String MESSAGE = "Only alphabets with spaces between allowed.";
}
