package com.krikbuzz.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Has no role field on purpose: a client that sends one is ignored. */
public record SignupRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Size(min = 8, max = 72) String password,
        @NotBlank @Size(max = 60) String name) {

    @Override
    public String toString() { // never print the password
        return "SignupRequest[email=" + email + "]";
    }
}
