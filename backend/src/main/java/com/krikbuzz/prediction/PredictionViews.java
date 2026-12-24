package com.krikbuzz.prediction;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;

/** JSON shapes of the prediction and leaderboard endpoints. */
public final class PredictionViews {
    private PredictionViews() { }

    public record PredictionRequest(
            @NotNull @Min(1) Integer innings,
            @NotNull @Min(1) Integer over,
            @NotNull @Pattern(regexp = Bucket.PATTERN, message = "must be 0-5, 6-10 or 11+") String bucket) { }

    /**
     * @param status OPEN: the over has not started. LOCKED: it has. SCORED: points are final.
     *               VOID: the innings ended before the over was bowled.
     */
    public record PredictionView(long id, int innings, int over, String bucket, String status, Integer actualRuns,
                                 Integer points, Instant createdAt) { }

    public record OverRef(int innings, int over) { }

    /** @param nextOver the first over that can still be predicted, or null if the match is finished */
    public record MyPredictions(OverRef nextOver, List<PredictionView> predictions) { }

    public record LeaderboardRow(int rank, String name, int points, int predictions, int exact) { }

    /** @param you the caller's own row; null if not signed in or not on the board yet */
    public record LeaderboardView(List<LeaderboardRow> leaderboard, int page, int size, long total, LeaderboardRow you) { }

    /** Sent over the WebSocket after an over is scored. Fans can work out their own points from runs. */
    public record LeaderboardMessage(String type, int innings, int over, int runs, List<LeaderboardRow> leaderboard) { }
}
