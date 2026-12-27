package com.krikbuzz.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GroundingTest {
    private static final String FACT = "Arin Vale is the top scorer with 45 runs off 30 balls in the current innings.";

    @ParameterizedTest
    @ValueSource(strings = {
            "Arin Vale leads the way with 45 runs off 30 balls in the current innings!",
            "It is Arin Vale who tops the scoring, 45 runs from 30 balls."})
    void rewordingIsFine(String text) {
        assertThat(Grounding.sameFacts(FACT, text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Arin Vale leads with 46 runs off 30 balls.",                   // changed number
            "Arin Vale leads with 30 runs off 45 balls.",                   // swapped
            "Arin Vale leads with 45 runs.",                                // dropped
            "Arin Vale leads with 45 runs off 30 balls and 7 fours.",       // added number
            "Arin Vale leads with 45 runs off 30 balls and six fours.",     // added in words
            "Arin Vale leads with 45 runs off 30 balls, ahead of Kohli.",   // added name
            "Kohli and Arin Vale lead with 45 runs off 30 balls.",          // added name at the start
            "Dev Marlow leads with 45 runs off 30 balls.",                  // other name
            "Arin Vale is not the top scorer with 45 runs off 30 balls.",   // turned around
            "Arin Vale leads with 45 runs off 30 balls, a new record."})    // invented claim
    void anyChangedFactIsRefused(String text) {
        assertThat(Grounding.sameFacts(FACT, text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"need", "won", "lost", "finished", "require", "chased"})
    void anotherTeamWithAOneWordNameIsRefused(String verb) {
        String fact = "King " + verb + " 45 runs from 30 balls.";
        assertThat(Grounding.sameFacts(fact, fact)).isTrue();
        assertThat(Grounding.sameFacts(fact, fact.replace("King", "Dhurandhar"))).isFalse();
    }

    @Test
    void swappedPlayersAreRefused() {
        assertThat(Grounding.sameFacts("Top: Arin Vale 45, Dev Marlow 30.", "Top: Dev Marlow 45, Arin Vale 30.")).isFalse();
    }

    @Test
    void theWordTheIsNotAName() {
        String report = "King finished on 130/7. The top scorer was Shah Rukh Khan (32 off 34). Dhurandhar won by 34 runs. The batters hit 8 fours.";
        assertThat(Grounding.sameFacts(report, "King finished on 130/7. Their top scorer was Shah Rukh Khan with 32 off 34. "
                + "Dhurandhar won by 34 runs. Along the way, the batters hit 8 fours.")).isTrue();
        assertThat(Grounding.sameFacts(report, "King finished on 130/7. The top scorer was Bobby Deol with 32 off 34. "
                + "Dhurandhar won by 34 runs. The batters hit 8 fours.")).isFalse();
        assertThat(Grounding.sameFacts(report, "King finished on 130/7. The top scorer was Shah Rukh Khan with 34 off 32. "
                + "Dhurandhar won by 34 runs. The batters hit 8 fours.")).isFalse();
    }
}
