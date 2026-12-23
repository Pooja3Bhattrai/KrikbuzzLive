package com.krikbuzz.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.user.UserRepository;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private AuthService auth;

    @BeforeEach
    void setUp() {
        when(passwords.encode(any())).thenReturn("dummy-hash");
        auth = new AuthService(users, passwords, mock(TokenService.class), Clock.systemUTC());
    }

    @Test
    void unknownEmailStillPaysForOnePasswordCheck() {
        when(users.findByEmail("ghost@example.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> auth.login(new LoginRequest(" Ghost@Example.com ", "whatever")))
                .isInstanceOf(ApiException.class).hasMessage("Incorrect email or password");
        verify(passwords).matches(eq("whatever"), eq("dummy-hash"));
    }

    @Test
    void rejectsPasswordOver72BytesInsteadOfTruncatingIt() {
        String fortyChars = "é".repeat(40); // 80 bytes in UTF-8
        assertThatThrownBy(() -> auth.signup(new SignupRequest("fan@example.com", fortyChars, "Fan")))
                .isInstanceOf(ApiException.class).hasMessage("Password is too long");
        verify(users, never()).saveAndFlush(any());
    }
}
