package com.krikbuzz.support;

import com.krikbuzz.ai.AiException;
import com.krikbuzz.ai.AiProvider;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Stands in for the AI service, so that tests can make it lie, fail or hang. Add it with @Import(FakeAi.Config.class). */
public class FakeAi implements AiProvider {
    @TestConfiguration
    public static class Config {
        @Bean
        FakeAi fakeAi() { return new FakeAi(); }
    }

    public interface Script {
        String answer(String instructions, String input) throws AiException;
    }

    public final List<String> inputs = new CopyOnWriteArrayList<>();
    private volatile Script script = (i, t) -> "";

    public void answers(Script next) {
        inputs.clear();
        script = next;
    }

    /** Makes callers use their fallback. */
    public static AiException down() { return new AiException("down", false, null, null); }

    @Override
    public String name() { return "fake"; }

    @Override
    public Reply complete(String instructions, String input, Duration timeout) throws AiException {
        inputs.add(input);
        return new Reply(script.answer(instructions, input), false);
    }
}
