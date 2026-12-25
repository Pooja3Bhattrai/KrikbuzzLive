package com.krikbuzz.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.krikbuzz.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

/** Regression: 600 wrong passwords in 9 seconds were all checked. Smaller limits than production keep the test short. */
@TestPropertySource(properties = {
        "krikbuzz.login-limit.account-from-address.max=5", "krikbuzz.login-limit.account-from-address.window=3s",
        "krikbuzz.login-limit.address.max=12", "krikbuzz.login-limit.address.window=60s",
        "krikbuzz.login-limit.account.max=8", "krikbuzz.login-limit.account.window=60s"})
class LoginLimitIT extends IntegrationTest {
    private static final String RIGHT = "right-password";
    private String email;

    @BeforeEach
    void signUp() throws Exception {
        clearRateLimits();
        email = newAccount();
    }

    private String newAccount() throws Exception {
        String address = "fan-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","name":"Fan"}""".formatted(address, RIGHT)));
        return address;
    }

    private MockHttpServletResponse login(String email, String password, String ip) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s"}""".formatted(email, password)).with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })).andReturn().getResponse();
    }

    private int status(String email, String password, String ip) throws Exception {
        return login(email, password, ip).getStatus();
    }

    @Test
    void theSixthFailureIsRefusedAndSaysWhenToRetry() throws Exception {
        for (int i = 0; i < 5; i++) assertThat(status(email, "wrong", "10.0.0.1")).isEqualTo(401);
        var refused = login(email, "wrong", "10.0.0.1");
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(Integer.parseInt(refused.getHeader("Retry-After"))).isBetween(1, 3);
        assertThat(refused.getContentAsString()).contains("Too many attempts. Try again in ");
        // Otherwise an attacker could keep guessing and would learn when a guess is right.
        assertThat(status(email, RIGHT, "10.0.0.1")).as("right password while blocked").isEqualTo(429);
    }

    @Test
    void theOwnerGetsInAgainAfterTheTimeInRetryAfter() throws Exception {
        for (int i = 0; i < 6; i++) status(email, "wrong", "10.0.0.1");
        int wait = Integer.parseInt(login(email, RIGHT, "10.0.0.1").getHeader("Retry-After"));
        Thread.sleep(wait * 1000L);
        assertThat(status(email, RIGHT, "10.0.0.1")).isEqualTo(200);
    }

    @Test
    void anAttackerElsewhereDoesNotLockTheOwnerOut() throws Exception {
        for (int i = 0; i < 20; i++) status(email, "wrong", "10.6.6.6");
        assertThat(status(email, "wrong", "10.6.6.6")).isEqualTo(429);
        assertThat(status(email, RIGHT, "10.0.0.1")).isEqualTo(200);
    }

    @Test
    void successfulLoginsNeverCount() throws Exception {
        for (int i = 0; i < 20; i++) assertThat(status(email, RIGHT, "10.0.0.1")).isEqualTo(200);
    }

    @Test
    void signingInToYourOwnAccountDoesNotBuyMoreGuesses() throws Exception {
        String attackersOwn = newAccount();
        int checked = 0;
        for (int i = 0; i < 30; i++) {
            if (status("victim-" + i + "@example.com", "wrong", "10.6.6.6") == 401) checked++;
            status(attackersOwn, RIGHT, "10.6.6.6");
        }
        assertThat(checked).isEqualTo(12);
    }

    @Test
    void changingAddressOrSpellingDoesNotBuyMoreGuesses() throws Exception {
        int checked = 0;
        for (int i = 0; i < 30; i++) {
            String spelling = i % 2 == 0 ? email.toUpperCase() : "  " + email + " ";
            if (status(spelling, "wrong", "10.0.1." + i) == 401) checked++;
        }
        assertThat(checked).as("one account from 30 addresses").isEqualTo(8);
        clearRateLimits();
        checked = 0;
        for (int i = 0; i < 30; i++) if (status("a" + i + "@example.com", "wrong", "2001:db8:1:2::" + i) == 401) checked++;
        assertThat(checked).as("many accounts from one IPv6 network").isEqualTo(12);
    }

    @Test
    void aClientCannotChooseItsOwnAddress() throws Exception {
        int checked = 0;
        for (int i = 0; i < 10; i++) {
            int status = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .header("X-Forwarded-For", "10.9.9." + i).header("Forwarded", "for=10.9.9." + i)
                    .content("{\"email\":\"" + email + "\",\"password\":\"wrong\"}")).andReturn().getResponse().getStatus();
            if (status == 401) checked++;
        }
        assertThat(checked).isEqualTo(5);
    }

    @Test
    void anUnknownEmailIsLimitedExactlyLikeARealOne() throws Exception {
        List<String> real = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            var a = login(email, "wrong", "10.0.0.1");
            var b = login("ghost@example.com", "wrong", "10.0.0.2");
            real.add(a.getStatus() + a.getContentAsString().replaceAll("\\d+ seconds?", "N seconds"));
            unknown.add(b.getStatus() + b.getContentAsString().replaceAll("\\d+ seconds?", "N seconds"));
        }
        assertThat(real).isEqualTo(unknown);
        assertThat(real.getLast()).startsWith("429");
    }

    @Test
    void attemptsAtTheSameMomentCannotSlipPastTheLimit() throws Exception {
        var start = new CountDownLatch(1);
        List<Future<Integer>> attempts = new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(40)) {
            for (int i = 0; i < 40; i++) {
                attempts.add(pool.submit(() -> {
                    start.await();
                    return status(email, "wrong", "10.0.0.1");
                }));
            }
            start.countDown();
            for (var a : attempts) statuses.add(a.get());
        }
        assertThat(statuses).filteredOn(s -> s == 401).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(35);
    }

    @Test
    void emailsAreNotReadableInRedis() throws Exception {
        status(email, "wrong", "10.0.0.1");
        assertThat(rateLimitKeys()).hasSize(3).noneMatch(key -> key.contains("fan-") || key.contains("@"));
    }
}
