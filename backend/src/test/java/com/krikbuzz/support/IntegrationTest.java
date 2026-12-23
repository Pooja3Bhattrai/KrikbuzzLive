package com.krikbuzz.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Full application against real PostgreSQL. Uses TEST_DB_URL when set (./dev.sh test does this),
 * otherwise starts a throwaway container, which needs Docker. Every table is emptied before each test.
 */
@SpringBootTest(properties = {
        "krikbuzz.jwt.secret=" + IntegrationTest.JWT_SECRET,
        "krikbuzz.admin.email=" + IntegrationTest.ADMIN_EMAIL,
        "krikbuzz.admin.password=" + IntegrationTest.ADMIN_PASSWORD,
        "krikbuzz.simulator.enabled=false" // tests decide when balls are bowled
})
@AutoConfigureMockMvc
public abstract class IntegrationTest {
    protected static final String JWT_SECRET = "test-only-secret-test-only-secret-test-only";
    protected static final String ADMIN_EMAIL = "admin@test.local";
    protected static final String ADMIN_PASSWORD = "test-only-admin-password";

    private static PostgreSQLContainer<?> container;

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;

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

    @BeforeEach
    void emptyDatabase() {
        String database = jdbc.queryForObject("SELECT current_database()", String.class);
        if (!database.contains("test")) {
            throw new IllegalStateException("Refusing to truncate a database not named *test*: " + database);
        }
        jdbc.execute("TRUNCATE users, matches, players, innings, balls, ai_commentaries, match_events, "
                + "predictions, prediction_results, chat_messages RESTART IDENTITY CASCADE");
    }

    /** Loads the real demo match, using the same script as production. */
    protected void seedDemoMatch() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V5__demo_match.sql")).execute(jdbc.getDataSource());
    }
}
