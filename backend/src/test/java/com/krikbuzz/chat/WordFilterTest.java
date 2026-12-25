package com.krikbuzz.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WordFilterTest {
    private final WordFilter filter = new WordFilter();

    @ParameterizedTest
    @ValueSource(strings = {"you idiot", "You IDIOT!", "1d10t", "i d i o t", "i.d.i.o.t", "idiooot", "ídiot", "!diot", "id\u200Biot",
            "go kill   yourself", "tu chutiya hai"})
    void blocksAbuseAndSimpleDisguises(String text) {
        assertThat(filter.isAbusive(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"What a fantastic six!", "That was a terrible shot", "Shiitake for dinner", "4 4 6 what an over!!", "a b c d",
            "Dickens would write about this", "Scunthorpe fans are here", "वाह क्या छक्का है"})
    void leavesNormalMessagesAlone(String text) {
        assertThat(filter.isAbusive(text)).isFalse();
        assertThat(filter.looksLikeSpam(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"win big at https://bet.example", "www.free-money.example", "visit cheap-tickets.com now", "call +977 980-000-0000",
            "write me: a.b@mail.example"})
    void recognisesSpam(String text) {
        assertThat(filter.looksLikeSpam(text)).isTrue();
    }
}
