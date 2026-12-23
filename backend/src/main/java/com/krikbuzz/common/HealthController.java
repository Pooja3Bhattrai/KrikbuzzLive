package com.krikbuzz.common;

import io.swagger.v3.oas.annotations.Operation;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Liveness only. Readiness, which includes the database, is /actuator/health/readiness. */
@RestController
public class HealthController {
    @Operation(summary = "Is the process up?")
    @GetMapping("/api/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
