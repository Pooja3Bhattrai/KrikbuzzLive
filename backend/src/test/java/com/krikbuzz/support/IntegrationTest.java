package com.krikbuzz.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Full application against real PostgreSQL and Redis. Uses TEST_DB_URL and TEST_REDIS_PORT when set (./dev.sh test
 * sets both), otherwise starts throwaway containers, which need Docker. Every table is emptied before each test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "krikbuzz.jwt.secret=" + IntegrationTest.JWT_SECRET,
        "krikbuzz.admin.email=" + IntegrationTest.ADMIN_EMAIL,
        "krikbuzz.admin.password=" + IntegrationTest.ADMIN_PASSWORD,
        "krikbuzz.demo-fan.email=demo-fan@test.local", "krikbuzz.demo-fan.password=demo-fan-password",
        "spring.data.redis.database=1", // a running application uses 0
        "krikbuzz.simulator.enabled=false", // tests decide when balls are bowled
        "krikbuzz.predictions.auto-score=false", // and when overs are scored
        "krikbuzz.commentary.enabled=false", "krikbuzz.summaries.enabled=false",
        "krikbuzz.ai.failures-before-pause=1000000", // tests share one application; AiClientTest covers the breaker
        "krikbuzz.ai.api-key=", // never spend a real key on tests; FakeAi stands in where a test needs answers
        "spring.datasource.hikari.connection-init-sql=SET lock_timeout = '10s'" // a lock bug fails a test, not freezes it
})
@AutoConfigureMockMvc
public abstract class IntegrationTest {
    protected static final String JWT_SECRET = "test-only-secret-test-only-secret-test-only";
    protected static final String ADMIN_EMAIL = "admin@test.local";
    protected static final String ADMIN_PASSWORD = "test-only-admin-password";

    private static PostgreSQLContainer<?> container;
    private static GenericContainer<?> redisContainer;

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        if (url != null) {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> System.getenv("DB_USER"));
            registry.add("spring.datasource.password", () -> System.getenv("DB_PASSWORD"));
            return;
        }
        if (container == null) {
            container = new PostgreSQLContainer<>("postgres:17-alpine");
            container.start();
        }
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        String port = System.getenv("TEST_REDIS_PORT");
        if (port != null) {
            registry.add("spring.data.redis.port", () -> port);
            return;
        }
        if (redisContainer == null) {
            redisContainer = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);
            redisContainer.start();
        }
        registry.add("spring.data.redis.host", redisContainer::getHost);
        registry.add("spring.data.redis.port", () -> redisContainer.getMappedPort(6379));
    }

    @BeforeEach
    void emptyDatabase() {
        String database = jdbc.queryForObject("SELECT current_database()", String.class);
        if (!database.contains("test")) {
            throw new IllegalStateException("Refusing to truncate a database not named *test*: " + database);
        }
        String truncate = "TRUNCATE users, matches, players, innings, balls, ai_commentaries, match_events, predictions, "
                + "prediction_results, over_results, leaderboard, chat_messages RESTART IDENTITY CASCADE";
        for (int attempt = 1; ; attempt++) {
            try {
                jdbc.execute(truncate);
                return;
            } catch (PessimisticLockingFailureException e) { // deadlock with a feed that is still polling
                if (attempt == 5) throw e;
            }
        }
    }

    protected Set<String> rateLimitKeys() {
        return redis.keys("krikbuzz:limit:*");
    }

    /** Counters outlive a test. Tests use database 1, so a running application is not affected. */
    protected void clearRateLimits() {
        redis.delete(rateLimitKeys());
    }

    /** Loads the real demo match, using the same scripts as production. */
    protected void seedDemoMatch() {
        seedMatch("demo");
    }

    /** The demo match under another id. Feeds stay in memory between tests, so WebSocket tests need fresh ids. */
    protected void seedMatch(String id) {
        try {
            for (String file : new String[] {"V5__demo_match.sql", "V8__bollywood_names.sql"}) {
                String script = new ClassPathResource("db/migration/" + file).getContentAsString(StandardCharsets.UTF_8);
                jdbc.execute(script.replace("'demo'", "'" + id + "'"));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
