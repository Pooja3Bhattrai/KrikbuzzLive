package com.krikbuzz.user;

import java.util.UUID;

/** The parts of an account that are safe to send to its owner. */
public record UserResponse(UUID id, String email, String name, Role role) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getName(), user.getRole());
    }
}
