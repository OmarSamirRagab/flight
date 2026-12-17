package com.odeysys.admin.auth.dto;

/**
 * {@code {"message": "..."}}: legacy {@code ChangePasswordResponseDto}, and {@code ResponseMessageDto} with only the
 * message set (its other fields were left out when null).
 */
public record MessageResponse(String message) {
}
