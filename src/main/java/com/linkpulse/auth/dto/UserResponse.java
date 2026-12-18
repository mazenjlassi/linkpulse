package com.linkpulse.auth.dto;

import com.linkpulse.user.Role;
import com.linkpulse.user.User;

import java.time.Instant;

public record UserResponse(
        Long id,
        String email,
        Role role,
        boolean enabled,
        Instant createdAt
) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole(), user.isEnabled(), user.getCreatedAt());
    }
}
