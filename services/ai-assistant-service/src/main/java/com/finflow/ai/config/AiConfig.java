package com.finflow.ai.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class AiConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Bounded pool for model and retrieval calls. Bounding it protects Ollama from a request storm; a call that
     * waits longer than its budget degrades to the deterministic fallback instead of hanging the API.
     */
    @Bean(destroyMethod = "shutdown")
    public ExecutorService aiExecutor() {
        return Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "ai-assistant");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Bean
    public OpenAPI aiOpenApi() {
        return new OpenAPI().info(new Info()
                .title("FinFlow AI Assistant API")
                .version("v1")
                .description("Advisory RAG + LLM investigation. Java owns every financial fact."));
    }
}
