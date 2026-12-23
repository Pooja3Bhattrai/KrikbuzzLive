package com.krikbuzz.auth;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    @Override
    public String toString() { // never print the password
        return "LoginRequest[email=" + email + "]";
    }
}
