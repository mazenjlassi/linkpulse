package com.linkpulse.admin.dto;

import com.linkpulse.user.Role;
import com.linkpulse.user.User;

import java.time.Instant;

public record AdminUserResponse(
        Long id,
        String email,
        Role role,
        boolean enabled,
        Instant createdAt
) {
    public static AdminUserResponse from(User user) {
        return new AdminUserResponse(user.getId(), user.getEmail(), user.getRole(), user.isEnabled(), user.getCreatedAt());
    }
}
