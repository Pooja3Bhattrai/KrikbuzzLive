package com.krikbuzz.auth;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import com.krikbuzz.user.UserResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final Clock clock;
    /** Compared against when the email is unknown, so both failure cases cost one BCrypt check. */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwords, TokenService tokens, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
        this.dummyHash = passwords.encode("no-such-user");
    }

    public AuthResponse signup(SignupRequest request) {
        return respond(createUser(request.email(), request.password(), request.name(), Role.FAN));
    }

    public AuthResponse login(LoginRequest request) {
        Optional<User> user = users.findByEmail(normalize(request.email()));
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean matches = passwords.matches(request.password(), hash);
        if (user.isEmpty() || !matches) {
            // One message for both cases: do not reveal which emails are registered.
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Incorrect email or password");
        }
        return respond(user.get());
    }

    /**
     * Not @Transactional on purpose. BCrypt takes tens of milliseconds, and a surrounding transaction could hold
     * a pooled connection for all of it. The insert is one statement, so it is atomic by itself.
     */
    User createUser(String email, String password, String name, Role role) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
        User user = new User(normalize(email), name.strip(), passwords.encode(password), role, clock.instant());
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // No "does it exist?" query first: two simultaneous signups would both pass it.
            // The unique constraint is the only check that cannot be raced.
            if (isDuplicateEmail(e)) {
                throw new ApiException(HttpStatus.CONFLICT, "That email is already registered");
            }
            throw e;
        }
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean isDuplicateEmail(DataIntegrityViolationException e) {
        return e.getCause() instanceof org.hibernate.exception.ConstraintViolationException c
                && "uq_users_email".equals(c.getConstraintName());
    }

    private AuthResponse respond(User user) {
        return new AuthResponse(tokens.issue(user), UserResponse.from(user));
    }
}
