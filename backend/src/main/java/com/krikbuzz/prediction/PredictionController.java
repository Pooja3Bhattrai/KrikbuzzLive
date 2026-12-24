package com.krikbuzz.prediction;

import com.krikbuzz.prediction.PredictionViews.LeaderboardView;
import com.krikbuzz.prediction.PredictionViews.MyPredictions;
import com.krikbuzz.prediction.PredictionViews.PredictionRequest;
import com.krikbuzz.prediction.PredictionViews.PredictionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}")
public class PredictionController {
    private final PredictionService predictions;
    private final LeaderboardService leaderboard;

    public PredictionController(PredictionService predictions, LeaderboardService leaderboard) {
        this.predictions = predictions;
        this.leaderboard = leaderboard;
    }

    @Operation(summary = "Predict the runs in an over that has not started",
            security = @SecurityRequirement(name = "bearer"))
    @PostMapping("/predictions")
    @ResponseStatus(HttpStatus.CREATED)
    public PredictionView predict(@PathVariable String id, @AuthenticationPrincipal Jwt jwt,
                                  @Valid @RequestBody PredictionRequest request) {
        return predictions.submit(id, UUID.fromString(jwt.getSubject()), request);
    }

    @Operation(summary = "The caller's predictions and the next over open for predicting",
            security = @SecurityRequirement(name = "bearer"))
    @GetMapping("/predictions")
    public MyPredictions mine(@PathVariable String id, @AuthenticationPrincipal Jwt jwt,
                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return predictions.mine(id, UUID.fromString(jwt.getSubject()), limit);
    }

    @Operation(summary = "Fans by points; includes the caller's own row when a token is sent")
    @GetMapping("/leaderboard")
    public LeaderboardView leaderboard(@PathVariable String id, @AuthenticationPrincipal Jwt jwt,
                                       @RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return leaderboard.page(id, jwt == null ? null : UUID.fromString(jwt.getSubject()), page, size);
    }
}
