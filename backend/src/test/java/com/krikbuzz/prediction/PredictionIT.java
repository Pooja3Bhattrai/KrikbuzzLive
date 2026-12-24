package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.BallIngestionService;
import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.Dismissal;
import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.prediction.PredictionViews.PredictionRequest;
import com.krikbuzz.support.IntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(60)
class PredictionIT extends IntegrationTest {
    @Autowired PredictionService predictions;
    @Autowired PredictionScorer scorer;
    @Autowired LeaderboardService leaderboard;
    @Autowired BallIngestionService ingestion;
    @Autowired SimulatorService simulator;
    @Autowired PlatformTransactionManager transactions;

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private UUID asha;
    private UUID ben;
    private UUID cara;

    @BeforeEach
    void seed() {
        seedDemoMatch();
        asha = fan("Asha");
        ben = fan("Ben");
        cara = fan("Cara");
    }

    @AfterEach
    void stopThreads() {
        pool.shutdownNow();
    }

    private UUID fan(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users VALUES (?, ?, ?, 'hash', 'FAN', now())", id, id + "@example.com", name);
        return id;
    }

    private void bowl(Delivery... deliveries) {
        for (Delivery d : deliveries) ingestion.ingest("demo", UUID.randomUUID(), d);
    }

    private void bowlOver(int firstBallRuns) {
        bowl(Delivery.runs(firstBallRuns));
        for (int i = 0; i < 5; i++) bowl(Delivery.runs(0));
    }

    /** 201 if accepted, otherwise the status of the refusal. */
    private int predict(UUID fan, int innings, int over, String bucket) {
        try {
            predictions.submit("demo", fan, new PredictionRequest(innings, over, bucket));
            return 201;
        } catch (ApiException e) {
            return e.getStatus().value();
        }
    }

    private int scoreAll() {
        int overs = 0;
        while (scorer.scoreNext().isPresent()) overs++;
        return overs;
    }

    private int points(UUID fan) {
        return jdbc.queryForObject("SELECT coalesce(max(points), -1) FROM leaderboard WHERE user_id = ?", Integer.class, fan);
    }

    private <T> List<T> together(int threads, Callable<T> task) throws Exception {
        var start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (var f : futures) results.add(f.get());
        return results;
    }

    // --- locking ---

    @Test
    void anOverLocksAtItsFirstDeliveryEvenIfThatIsAWide() {
        assertThat(predict(asha, 1, 1, "0-5")).isEqualTo(201);
        bowl(Delivery.wide(1));
        assertThat(predict(ben, 1, 1, "0-5")).isEqualTo(409);
        assertThat(predict(ben, 1, 2, "0-5")).isEqualTo(201);
        for (int i = 0; i < 6; i++) bowl(Delivery.runs(0));
        assertThat(predict(cara, 1, 2, "0-5")).as("over 1 is done, over 2 has not started").isEqualTo(201);
        assertThat(predict(cara, 1, 1, "0-5")).as("a finished over").isEqualTo(409);
    }

    @Test
    void aPredictionWaitsForABallThatIsBeingSavedAndIsThenRefused() throws Exception {
        var saved = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        Future<?> ball = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            bowl(Delivery.runs(0));
            saved.countDown();
            await(commit);
        }));
        saved.await();
        Future<Integer> late = pool.submit(() -> predict(asha, 1, 1, "0-5"));
        assertThat(isWaiting(late)).as("must not decide before the ball commits").isTrue();
        assertThat(predict(ben, 1, 2, "0-5")).as("other overs are not affected").isEqualTo(201);
        commit.countDown();
        ball.get();
        assertThat(late.get()).isEqualTo(409);
    }

    @Test
    void theOverCannotStartWhileAPredictionForItIsBeingSaved() throws Exception {
        var saved = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        Future<?> prediction = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            predict(asha, 1, 1, "0-5");
            saved.countDown();
            await(commit);
        }));
        saved.await();
        Future<?> ball = pool.submit(() -> bowl(Delivery.runs(0)));
        assertThat(isWaiting(ball)).isTrue();
        commit.countDown();
        prediction.get();
        ball.get();
        assertThat(jdbc.queryForObject("SELECT p.created_at < b.created_at FROM predictions p, balls b", Boolean.class)).isTrue();
    }

    @Test
    void savingAPredictionDoesNotMakeTheSimulatorSkipItsTurn() throws Exception {
        var saved = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        Future<?> prediction = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            predict(asha, 1, 7, "0-5");
            saved.countDown();
            await(commit);
        }));
        saved.await();
        assertThat(simulator.bowlIfDue("demo")).isTrue();
        commit.countDown();
        prediction.get();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isWaiting(Future<?> task) throws Exception {
        try {
            task.get(500, TimeUnit.MILLISECONDS);
            return false;
        } catch (TimeoutException e) {
            return true;
        }
    }

    // --- one per fan, valid targets ---

    @Test
    void simultaneousSubmissionsSaveExactlyOne() throws Exception {
        assertThat(together(12, () -> predict(asha, 1, 3, "11+"))).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(predict(asha, 1, 3, "0-5")).as("cannot be changed").isEqualTo(409);
        assertThat(jdbc.queryForList("SELECT bucket FROM predictions", String.class)).containsExactly("11+");
    }

    @Test
    void onlyOversThatCanHappenSoonCanBePredicted() {
        assertThat(predict(asha, 1, 20, "0-5")).isEqualTo(201);
        assertThat(predict(asha, 1, 21, "0-5")).isEqualTo(400);
        assertThat(predict(asha, 2, 1, "0-5")).isEqualTo(201);
        assertThat(predict(asha, 3, 1, "0-5")).isEqualTo(400);
        jdbc.update("UPDATE matches SET simulated = false, current_innings = 2");
        jdbc.update("INSERT INTO innings (match_id, innings_number, batting_team, bowling_team, status, striker_id, "
                + "non_striker_id) SELECT match_id, 2, bowling_team, batting_team, 'LIVE', striker_id, non_striker_id FROM innings");
        assertThat(predict(asha, 3, 1, "0-5")).as("a real match has two innings").isEqualTo(400);
        assertThat(predict(asha, 1, 5, "0-5")).as("a finished innings").isEqualTo(409);
    }

    // --- scoring ---

    @Test
    void pointsUseEveryRunInTheOverIncludingExtras() {
        predict(asha, 1, 1, "6-10");
        predict(ben, 1, 1, "0-5");
        bowl(Delivery.wide(5), Delivery.byes(1), Delivery.runs(0), Delivery.runs(0), Delivery.runs(0), Delivery.runs(0));
        assertThat(scoreAll()).as("over not finished").isZero();
        bowl(Delivery.runs(0)); // 6 runs in total, only 0 off the bat
        assertThat(scoreAll()).isEqualTo(1);
        assertThat(points(asha)).isEqualTo(10);
        assertThat(points(ben)).isEqualTo(3);
        assertThat(points(cara)).as("did not take part").isEqualTo(-1);
    }

    @Test
    void anOverIsScoredOnceEvenWhenServersWorkTogether() throws Exception {
        for (int over = 1; over <= 6; over++) {
            predict(asha, 1, over, "0-5");
            predict(ben, 1, over, "0-5");
        }
        for (int over = 1; over <= 6; over++) bowlOver(1);
        List<Integer> done = together(8, this::scoreAll);
        assertThat(done.stream().mapToInt(Integer::intValue).sum()).isEqualTo(6);
        assertThat(scoreAll()).isZero();
        assertThat(points(asha)).isEqualTo(60);
        assertThat(points(ben)).isEqualTo(60);
    }

    @Test
    void anInningsEndingMidOverScoresThatOverAndVoidsTheRest() throws Exception {
        predict(asha, 1, 2, "0-5");
        predict(asha, 1, 3, "0-5");
        for (int i = 0; i < 10; i++) bowl(Delivery.wicket(Dismissal.BOWLED)); // all out after 1.4 overs
        assertThat(scoreAll()).isEqualTo(2);
        assertThat(points(asha)).isEqualTo(10);
        mvc.perform(get("/api/matches/demo/predictions").with(as(asha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextOver.innings").value(2)).andExpect(jsonPath("$.nextOver.over").value(1))
                .andExpect(jsonPath("$.predictions[0].status").value("VOID"))
                .andExpect(jsonPath("$.predictions[1].status").value("SCORED"))
                .andExpect(jsonPath("$.predictions[1].points").value(10));
    }

    @Test
    void leaderboardAlwaysEqualsTheSumOfResults() throws Exception {
        String[] buckets = {"0-5", "6-10", "11+"};
        for (int i = 1; i <= 400; i++) {
            var next = predictions.mine("demo", asha, 1).nextOver();
            int n = i;
            for (UUID fan : List.of(asha, ben, cara)) {
                predict(fan, next.innings(), next.over(), buckets[Math.floorMod(fan.hashCode() + n, 3)]);
            }
            simulator.bowlNow("demo", 1);
            if (i % 50 == 0) scoreAll();
        }
        scoreAll();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM leaderboard l JOIN (
                    SELECT p.user_id, sum(r.points) points, count(*) scored, count(*) FILTER (WHERE r.points = 10) exact
                    FROM prediction_results r JOIN predictions p ON p.id = r.prediction_id GROUP BY p.user_id) t USING (user_id)
                WHERE (l.points, l.scored, l.exact) IS DISTINCT FROM (t.points, t.scored, t.exact)""", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM predictions p JOIN balls b USING (match_id, innings_number, over_number)
                WHERE p.created_at > b.created_at""", Integer.class)).as("predictions saved after their over started").isZero();
        assertThat(jdbc.queryForObject("SELECT min(scored) FROM leaderboard", Integer.class)).isGreaterThan(30);
    }

    // --- leaderboard and HTTP ---

    @Test
    void tiesShareARankAndPagesDoNotOverlap() throws Exception {
        UUID dan = fan("Dan");
        for (var row : List.of(List.of(asha, 30), List.of(ben, 20), List.of(cara, 20), List.of(dan, 5))) {
            jdbc.update("INSERT INTO leaderboard VALUES ('demo', ?, ?, 3, 0)", row.toArray());
        }
        mvc.perform(get("/api/matches/demo/leaderboard")).andExpect(status().isOk()) // public
                .andExpect(jsonPath("$.leaderboard[*].rank").value(contains(1, 2, 2, 4)))
                .andExpect(jsonPath("$.leaderboard[0].name").value("Asha"))
                .andExpect(jsonPath("$.leaderboard[0].email").doesNotExist())
                .andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.you").isEmpty());
        mvc.perform(get("/api/matches/demo/leaderboard?page=1&size=2").with(as(ben)))
                .andExpect(jsonPath("$.leaderboard[*].rank").value(contains(2, 4)))
                .andExpect(jsonPath("$.you.name").value("Ben")).andExpect(jsonPath("$.you.rank").value(2));
        mvc.perform(get("/api/matches/nope/leaderboard")).andExpect(status().isNotFound());
    }

    @Test
    void ranksMatchSqlRankForEveryPageSize() {
        for (int i = 0; i < 40; i++) {
            jdbc.update("INSERT INTO leaderboard VALUES ('demo', ?, ?, 5, 0)", fan("Fan " + i), (i * 7) % 9);
        }
        List<Integer> expected = jdbc.queryForList(
                "SELECT rank() OVER (ORDER BY points DESC) FROM leaderboard ORDER BY points DESC, user_id", Integer.class);
        for (int size : new int[] {1, 3, 7, 40}) {
            List<Integer> actual = new ArrayList<>();
            for (int page = 0; page * size < 40; page++) {
                leaderboard.page("demo", null, page, size).leaderboard().forEach(r -> actual.add(r.rank()));
            }
            assertThat(actual).as("page size " + size).isEqualTo(expected);
        }
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(UUID fan) {
        return jwt().jwt(j -> j.subject(fan.toString()));
    }

    private ResultActions postPrediction(String json) throws Exception {
        return mvc.perform(post("/api/matches/demo/predictions").with(as(asha)).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void httpContract() throws Exception {
        String body = "{\"innings\":1,\"over\":5,\"bucket\":\"6-10\"}";
        mvc.perform(post("/api/matches/demo/predictions").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/matches/demo/predictions")).andExpect(status().isUnauthorized());
        postPrediction(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.bucket").value("6-10")).andExpect(jsonPath("$.status").value("OPEN"));
        postPrediction(body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("You have already predicted this over"));
        postPrediction("{\"innings\":1,\"over\":6,\"bucket\":\"7-9\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.bucket").exists());
        postPrediction("{\"over\":0,\"bucket\":\"0-5\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.innings").exists()).andExpect(jsonPath("$.errors.over").exists());
    }

    @Test
    void lockIsReleasedQuickly() throws Exception {
        long start = System.nanoTime();
        together(50, () -> predict(fan("F"), 1, 9, "0-5"));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM predictions", Integer.class)).isEqualTo(50);
    }
}
