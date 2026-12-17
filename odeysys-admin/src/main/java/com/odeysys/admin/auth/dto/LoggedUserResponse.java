package com.odeysys.admin.auth.dto;

/**
 * Answer of {@code GET /Admin2/userDetails}; same fields and order as legacy {@code LoggedUserDto}. Legacy never
 * filled {@code phoneNumber}, so it is always null.
 *
 * @param userName the login name (legacy {@code user_alias})
 * @param name     "first last"
 * @param roleId   the first role of {@code TT_TS_USER_ROLES}, -1 when the user has none
 */
public record LoggedUserResponse(
        Integer userId,
        Integer roleId,
        String userName,
        String name,
        String email,
        String phoneNumber,
        Integer userType) {
}
