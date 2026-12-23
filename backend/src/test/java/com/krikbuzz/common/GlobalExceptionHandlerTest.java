package com.krikbuzz.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import org.junit.jupiter.api.Test;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private int statusFor(Exception rootCause) {
        return handler.handleUnexpected(new RuntimeException("wrapper", rootCause)).getStatusCode().value();
    }

    @Test
    void databaseOutagesAreRetryable() {
        assertThat(statusFor(new SQLTransientConnectionException("pool timed out"))).isEqualTo(503);
        assertThat(statusFor(new SQLException("connection failure", "08006"))).isEqualTo(503);
        assertThat(statusFor(new SQLException("terminating connection", "57P01"))).isEqualTo(503);
    }

    @Test
    void ourOwnBugsAreNot() {
        assertThat(statusFor(new SQLException("syntax error", "42601"))).isEqualTo(500);
        assertThat(statusFor(new IllegalStateException("bug"))).isEqualTo(500);
    }
}
