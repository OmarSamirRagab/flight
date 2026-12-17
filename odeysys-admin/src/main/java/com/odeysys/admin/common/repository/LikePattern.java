package com.odeysys.admin.common.repository;

import lombok.experimental.UtilityClass;

/** Bound values for SQL {@code LIKE}; {@code %}, {@code _} and {@code \} of the searched text are plain characters. */
@UtilityClass
public class LikePattern {

    public static String contains(String text) {
        return "%" + text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
