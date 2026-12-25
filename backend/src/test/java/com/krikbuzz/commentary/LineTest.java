package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.simulator.DeliveryGenerator;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LineTest {
    static final BallFacts DOT = ball("LEGAL", 0, 0, null);
    static final BallFacts SINGLE = ball("LEGAL", 1, 1, null);
    static final BallFacts FOUR = ball("LEGAL", 4, 4, null);
    static final BallFacts SIX = ball("LEGAL", 6, 6, null);
    static final BallFacts CAUGHT = ball("LEGAL", 0, 0, "CAUGHT");
    static final BallFacts WIDE = ball("WIDE", 1, 0, null);

    static BallFacts ball(String type, int runs, int batterRuns, String dismissal) {
        return new BallFacts(1, "demo", 1, 5, 2, type, runs, batterRuns, 0, 0, dismissal, true);
    }

    private static BallFacts named(String name) {
        return switch (name) {
            case "DOT" -> DOT; case "SINGLE" -> SINGLE; case "FOUR" -> FOUR; case "SIX" -> SIX; case "CAUGHT" -> CAUGHT; default -> WIDE;
        };
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "SIX    | That is a massive six! What a hit!",
            "SIX    | SIX! Clean, huge, and over the rope.",
            "FOUR   | Four runs! That one races to the boundary.",
            "SINGLE | A quick single, and the score ticks along.",
            "DOT    | No run this time, a tidy dot ball.",
            "CAUGHT | Caught! The batter has to go, a big wicket.",
            "WIDE   | Wide called, and that is one free run."})
    void trueLinesAreAccepted(String ball, String line) {
        assertThat(LineCheck.isTrue(line, named(ball))).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "SIX    | Kohli hits a massive six!",
            "SIX    | A massive six from Kohli!",
            "SIX    | A massive six over deep midwicket!",
            "SIX    | His third six, and that is 50 up!",
            "SIX    | Six! They need 20 more to win.",
            "SIX    | A lovely four!",
            "FOUR   | That is a huge six!",
            "SINGLE | Out! A big wicket.",
            "SINGLE | Four more to the total.",
            "SINGLE | A quiet dot ball.",
            "CAUGHT | Bowled him! What a wicket.",
            "CAUGHT | A quiet ball, nothing doing.",
            "DOT    | Wide down the side.",
            "WIDE   | They run hard."})
    void falseLinesAreRefused(String ball, String line) {
        assertThat(LineCheck.isTrue(line, named(ball))).isFalse();
    }

    @Test
    void everyPossibleBallGetsARuleBasedLine() {
        var generator = new DeliveryGenerator(new Random(7));
        for (int i = 0; i < 5000; i++) {
            Delivery d = generator.next();
            var ball = new BallFacts(i, "demo", i, 1, 1, d.type().name(), d.total(), d.batterRuns(), d.byeRuns(), d.legByeRuns(),
                    d.dismissal() == null ? null : d.dismissal().name(), true);
            String line = LineWriter.write(ball);
            assertThat(line).isNotBlank().hasSizeLessThan(160);
            assertThat(line).isEqualTo(LineWriter.write(ball));
        }
    }
}
