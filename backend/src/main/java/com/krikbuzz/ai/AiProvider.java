package com.krikbuzz.ai;

import java.time.Duration;

/** One language model service. Business code uses {@link AiClient}, which adds the safety around it. */
public interface AiProvider {
    /** @param text empty when {@code refused} */
    record Reply(String text, boolean refused) { }

    /** Stored next to what it wrote. */
    String name();

    /**
     * @param instructions ours
     * @param input data, possibly written by a stranger; sent as a separate message
     * @throws AiException if there is no usable answer in time
     */
    Reply complete(String instructions, String input, Duration timeout) throws AiException;
}
