package com.krikbuzz.auth;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final LoginGuard guard;

    public AuthController(AuthService auth, LoginGuard guard) {
        this.auth = auth;
        this.guard = guard;
    }

    @Operation(summary = "Create a FAN account and sign in")
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signup(@Valid @RequestBody SignupRequest request) {
        return auth.signup(request);
    }

    @Operation(summary = "Exchange email and password for an access token; 429 with Retry-After after too many failures")
    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        // getRemoteAddr is the real connection. A header such as X-Forwarded-For is whatever the client writes in it.
        return guard.attempt(request.email(), http.getRemoteAddr(), () -> auth.login(request));
    }
}
