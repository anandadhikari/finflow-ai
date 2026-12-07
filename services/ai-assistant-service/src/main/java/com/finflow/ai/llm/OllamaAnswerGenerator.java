package com.finflow.ai.llm;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

/** Spring AI adapter for the local Ollama chat model. */
@Component
public class OllamaAnswerGenerator implements AnswerGenerator {

    private final ChatClient chatClient;

    public OllamaAnswerGenerator(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public String generate(String systemPrompt, String userPrompt) {
        return chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .call()
                .content();
    }
}
