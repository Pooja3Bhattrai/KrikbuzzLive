package com.krikbuzz.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.krikbuzz.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AuthApiIT extends IntegrationTest {
    @Autowired AdminBootstrap adminBootstrap;

    @BeforeEach
    void forgetFailedLogins() {
        clearRateLimits();
    }

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions signup(String email) throws Exception {
        return postJson("/api/auth/signup", """
                {"email":"%s","password":"password","name":"Fan"}""".formatted(email));
    }

    private ResultActions login(String email, String password) throws Exception {
        return postJson("/api/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(email, password));
    }

    private static String token(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.token");
    }

    private int simulateStatus(String token) throws Exception {
        return mvc.perform(post("/api/matches/demo/simulate").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void healthIsPublicAndMatchesTheContract() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(content().json("{\"status\":\"ok\"}", true));
    }

    @Test
    void signupThenLoginThenReadOwnProfile() throws Exception {
        signup("Fan@Example.com").andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("fan@example.com"))
                .andExpect(content().string(not(containsString("$2a$")))); // no BCrypt hash in the body

        String token = token(login("FAN@example.com", "password").andExpect(status().isOk()));
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Fan"));

        String stored = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertThat(stored).startsWith("$2a$10$").doesNotContain("password");
    }

    @Test
    void roleSentByTheClientIsIgnored() throws Exception {
        ResultActions result = postJson("/api/auth/signup", """
                {"email":"sneaky@example.com","password":"password","name":"Sneaky","role":"ADMIN"}""");
        result.andExpect(status().isCreated()).andExpect(jsonPath("$.user.role").value("FAN"));
        assertThat(simulateStatus(token(result))).isEqualTo(403);
    }

    @Test
    void onlyAdminsPassTheSimulateRule() throws Exception {
        mvc.perform(post("/api/matches/demo/simulate")).andExpect(status().isUnauthorized());
        adminBootstrap.run(null);
        String admin = token(login(ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isOk()));
        assertThat(simulateStatus(admin)).isEqualTo(404); // allowed in, but there is no such match in this test
        seedDemoMatch();
        assertThat(simulateStatus(admin)).isEqualTo(200);
    }

    @Test
    void bootstrapNeverPromotesAnAccountSomeoneElseRegistered() throws Exception {
        signup(ADMIN_EMAIL).andExpect(status().isCreated());
        adminBootstrap.run(null);
        login(ADMIN_EMAIL, "password").andExpect(jsonPath("$.user.role").value("FAN"));
    }

    @Test
    void wrongPasswordAndUnknownEmailLookIdentical() throws Exception {
        signup("fan@example.com");
        String wrong = login("fan@example.com", "wrong-password").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknown = login("ghost@example.com", "wrong-password").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(wrong).isEqualTo(unknown).contains("Incorrect email or password");
    }

    @Test
    void missingOrInvalidTokenGetsAJson401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.detail").value("A valid access token is required"));
        mvc.perform(get("/api/me").header("Authorization", "Bearer not.a.token")).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidInputIsRejectedFieldByField() throws Exception {
        postJson("/api/auth/signup", """
                {"email":"nope","password":"short","name":" "}""").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.name").exists());
        postJson("/api/auth/signup", "{broken").andExpect(status().isBadRequest());
    }

    @Test
    void simultaneousSignupsWithOneEmailCreateExactlyOneAccount() throws Exception {
        int attempts = 12;
        var start = new CountDownLatch(1);
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(attempts)) {
            Callable<Integer> attempt = () -> {
                start.await();
                return signup("race@example.com").andReturn().getResponse().getStatus();
            };
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < attempts; i++) futures.add(pool.submit(attempt));
            start.countDown();
            for (var f : futures) statuses.add(f.get());
        }
        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test
    void openApiDocumentIsPublic() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/login']").exists());
    }

    @Test
    void theDemoFanIsOnlyAFan() throws Exception {
        adminBootstrap.run(null);
        adminBootstrap.run(null); // a second server or a restart
        String fan = token(login("demo-fan@test.local", "demo-fan-password").andExpect(status().isOk()));
        assertThat(simulateStatus(fan)).isEqualTo(403);
    }
}
