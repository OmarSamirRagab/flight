package com.odeysys.admin.auth.dto;

/** Rights on one tab; same JSON as legacy {@code Permission} ({@code isView}, {@code isEdit}, {@code isApprove}). */
public record MenuPermission(Boolean isView, Boolean isEdit, Boolean isApprove) {
}
