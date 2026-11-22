package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.tool.Tool;
import com.yansheng.aiknowledgebase.common.tool.ToolRegistry;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.service.impl.FunctionCallingServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** External model is replaced; the real loop and tool adapter must stop starting work. */
class AgentCancellationTest {
    @AfterEach void clearInterrupt() { Thread.interrupted(); }

    @Test void interruptionBeforeRunStartsPreventsTheFirstModelRequest() {
        AtomicInteger requests = new AtomicInteger();
        var service = service(requests, List.of(), false);
        Thread.currentThread().interrupt();
        assertThrows(CancellationException.class, () -> service.execute("question"));
        assertEquals(0, requests.get());
    }

    @Test void interruptionDuringFirstToolPreventsSecondToolAndNextModelTurn() {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger secondToolRuns = new AtomicInteger();
        Tool first = tool("first", () -> Thread.currentThread().interrupt());
        Tool second = tool("second", secondToolRuns::incrementAndGet);
        var service = service(requests, List.of(first, second), true);
        assertThrows(CancellationException.class, () -> service.execute("question"));
        assertEquals(1, requests.get());
        assertEquals(0, secondToolRuns.get());
    }

    private FunctionCallingServiceImpl service(AtomicInteger requests, List<Tool> tools, boolean callTools) {
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            int count = requests.incrementAndGet();
            AssistantMessage message = callTools && count == 1
                    ? AssistantMessage.builder().content("").toolCalls(List.of(
                            new AssistantMessage.ToolCall("a", "function", "first", "{}"),
                            new AssistantMessage.ToolCall("b", "function", "second", "{}"))).build()
                    : new AssistantMessage("answer");
            return new ChatResponse(List.of(new Generation(message)));
        });
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.getAllTools()).thenReturn(tools);
        return new FunctionCallingServiceImpl(model, registry, new ObjectMapper(), mock(TokenUsageService.class), 5);
    }

    private Tool tool(String name, Runnable action) {
        return new Tool() {
            public String getToolName() { return name; }
            public String getToolDescription() { return name; }
            public String getInputSchema() { return "{\"type\":\"object\",\"properties\":{}}"; }
            public String execute(Map<String, Object> params) { action.run(); return "done"; }
        };
    }
}
