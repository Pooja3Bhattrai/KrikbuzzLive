package com.krikbuzz.match;

import com.krikbuzz.match.MatchViews.BallsView;
import com.krikbuzz.match.MatchViews.MatchView;
import com.krikbuzz.match.MatchViews.ScorecardView;
import com.krikbuzz.match.MatchViews.SnapshotView;
import com.krikbuzz.match.simulator.SimulatorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class MatchController {
    private final MatchReader reader;
    private final SimulatorService simulator;

    public MatchController(MatchReader reader, SimulatorService simulator) {
        this.reader = reader;
        this.simulator = simulator;
    }

    @Operation(summary = "All matches with their current score")
    @GetMapping
    public List<MatchView> list() {
        return reader.matches();
    }

    @Operation(summary = "Current score with batting and bowling figures")
    @GetMapping("/{id}")
    public ScorecardView scorecard(@PathVariable String id) {
        return reader.scorecard(id);
    }

    @Operation(summary = "Scorecard and latest balls from the same moment; follow the WebSocket from match.lastSeq")
    @GetMapping("/{id}/snapshot")
    public SnapshotView snapshot(@PathVariable String id,
                                 @RequestParam(defaultValue = "200") @Min(1) @Max(500) int balls) {
        return reader.snapshot(id, balls);
    }

    @Operation(summary = "Balls after a sequence number, oldest first; without 'since', the most recent balls")
    @GetMapping("/{id}/balls")
    public BallsView balls(@PathVariable String id,
                           @RequestParam(required = false) @Min(0) Long since,
                           @RequestParam(defaultValue = "500") @Min(1) @Max(500) int limit) {
        return reader.balls(id, since, limit);
    }

    @Operation(summary = "Bowl balls immediately in a simulated match (ADMIN only)",
            security = @SecurityRequirement(name = "bearer"))
    @PostMapping("/{id}/simulate")
    public BallsView simulate(@PathVariable String id, @RequestParam(defaultValue = "1") @Min(1) @Max(300) int balls) {
        long first = simulator.bowlNow(id, balls);
        return reader.balls(id, first - 1, balls);
    }
}
