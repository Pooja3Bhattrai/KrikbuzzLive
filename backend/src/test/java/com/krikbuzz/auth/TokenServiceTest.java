package com.krikbuzz.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

class TokenServiceTest {
    private static final JwtProperties PROPS =
            new JwtProperties("unit-test-secret-unit-test-secret-123", "krikbuzz-live", Duration.ofHours(2));

    private final JwtDecoder decoder = new SecurityConfig().jwtDecoder(PROPS);

    private static String issue(JwtProperties props, Instant at) {
        User user = new User("fan@example.com", "Fan", "hash", Role.FAN, at);
        ReflectionTestUtils.setField(user, "id", UUID.fromString("00000000-0000-0000-0000-000000000001"));
        return new TokenService(new SecurityConfig().jwtEncoder(props), props, Clock.fixed(at, ZoneOffset.UTC)).issue(user);
    }

    @Test
    void roundTripCarriesIdentityRoleAndExpiry() {
        Jwt jwt = decoder.decode(issue(PROPS, Instant.now()));
        assertThat(jwt.getSubject()).isEqualTo("00000000-0000-0000-0000-000000000001");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("FAN");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(2));
    }

    @Test
    void rejectsExpiredToken() {
        String token = issue(PROPS, Instant.now().minus(Duration.ofHours(3)));
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenWhoseRoleWasEdited() {
        String[] parts = issue(PROPS, Instant.now()).split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertThat(payload).contains("FAN");
        String forged = parts[0] + "." + encode(payload.replace("FAN", "ADMIN")) + "." + parts[2];
        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsUnsignedToken() {
        String payload = issue(PROPS, Instant.now()).split("\\.")[1];
        String unsigned = encode("{\"alg\":\"none\"}") + "." + payload + ".";
        assertThatThrownBy(() -> decoder.decode(unsigned)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenSignedWithAnotherKeyOrIssuer() {
        var otherKey = new JwtProperties("another-secret-another-secret-another", PROPS.issuer(), PROPS.ttl());
        var otherIssuer = new JwtProperties(PROPS.secret(), "someone-else", PROPS.ttl());
        assertThatThrownBy(() -> decoder.decode(issue(otherKey, Instant.now()))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(issue(otherIssuer, Instant.now()))).isInstanceOf(JwtException.class);
    }

    private static String encode(String s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
