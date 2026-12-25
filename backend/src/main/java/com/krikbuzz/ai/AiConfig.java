package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AiConfig {
    @Bean
    @ConditionalOnExpression("!'${krikbuzz.ai.api-key:}'.isBlank()")
    AiProvider aiProvider(AiProperties properties, ObjectMapper json) {
        return new OpenAiCompatibleProvider(properties, json);
    }
}
