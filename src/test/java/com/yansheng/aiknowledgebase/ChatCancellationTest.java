package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.ChatServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WebSearchTool;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.controller.ChatController;
import com.yansheng.aiknowledgebase.config.JwtAuthenticationFilter;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.AsyncEvent;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import reactor.core.publisher.FluxSink;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.IOException;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatCancellationTest {
    private final List<String> saved = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong retrievalUser = new AtomicLong();
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger memories = new AtomicInteger();
    @AfterEach void cleanup() { Thread.interrupted(); }

    @Test void alreadyInterruptedStreamDoesNotStartGenerationOrSaveATurn() {
        ChatServiceImpl service = service(Flux.just("answer"));
        Thread.currentThread().interrupt();
        assertThrows(CancellationException.class, () -> service.streamAsk(5L, "q", token -> {}, refs -> {}));
        assertEquals(0, requests.get());
        assertTrue(saved.isEmpty());
    }

    @Test void interruptedStreamPreservesOnlyPartialAnswerAndNeverRemembersIt() {
        ChatServiceImpl service = service(Flux.just("first", "late"));
        service.streamAsk(5L, "q", token -> Thread.currentThread().interrupt(), refs -> {});
        assertEquals(List.of("user:q", "assistant:first\n\n[用户已停止生成]"), saved);
        assertEquals(0, memories.get());
    }

    @Test void servletDisconnectCancelsUpstreamAndPreservesPartialHistoryWithWorkerIdentity() throws Exception {
        AtomicReference<FluxSink<String>> source = new AtomicReference<>();
        CountDownLatch subscribed = new CountDownLatch(1), disposed = new CountDownLatch(1);
        var service = service(Flux.<String>create(sink -> { source.set(sink); subscribed.countDown(); }).doOnCancel(disposed::countDown));
        try (var runs = new ChatRunRegistry(300000)) {
            MockMvc http = http(service, runs);
            String token = jwt.generateToken(5L, "learner");
            String id = reserve(http, token);
            var response = http.perform(post("/api/chat/stream").header("Authorization", "Bearer " + token)
                    .contentType("application/json").content("{\"message\":\"q\",\"runId\":\"" + id + "\"}"))
                    .andExpect(request().asyncStarted()).andReturn();
            assertTrue(subscribed.await(2, TimeUnit.SECONDS)); assertEquals(5L, retrievalUser.get());
            assertNull(UserContext.get(), "JWT request identity must not leak to the next request");
            source.get().next("partial");
            assertTrue(response.getResponse().getContentAsString().contains("partial"));
            var async = (MockAsyncContext) response.getRequest().getAsyncContext();
            for (var listener : async.getListeners()) listener.onError(new AsyncEvent(async, new IOException("client disconnected")));
            assertTrue(disposed.await(2, TimeUnit.SECONDS));
            source.get().next("late");
            assertEquals(List.of("user:q", "assistant:partial\n\n[用户已停止生成]"), saved);
            assertEquals(0, memories.get());
        }
    }

    @Test void httpClearCancelsBeforeDeletionAndLateTokensCannotRestoreHistory() throws Exception {
        AtomicReference<FluxSink<String>> source = new AtomicReference<>();
        CountDownLatch subscribed = new CountDownLatch(1), disposed = new CountDownLatch(1);
        var service = service(Flux.<String>create(sink -> { source.set(sink); subscribed.countDown(); }).doOnCancel(disposed::countDown));
        try (var runs = new ChatRunRegistry(300000)) {
            var http = http(service, runs); String token = jwt.generateToken(5L, "learner"); String id = reserve(http, token);
            http.perform(post("/api/chat/stream").header("Authorization", "Bearer " + token)
                    .contentType("application/json").content("{\"message\":\"q\",\"runId\":\"" + id + "\"}"));
            assertTrue(subscribed.await(2, TimeUnit.SECONDS)); source.get().next("partial");
            http.perform(post("/api/chat/clear").header("Authorization", "Bearer " + token)).andExpect(jsonPath("$.code").value(200));
            assertTrue(disposed.await(2, TimeUnit.SECONDS)); source.get().next("late");
            assertTrue(saved.isEmpty()); assertEquals(0, memories.get());
        }
    }

    @Test void cancelEndpointIsIdempotentAndDoesNotCancelOtherAccounts() throws Exception {
        try (var runs = new ChatRunRegistry(300000)) {
            var http = http(service(Flux.never()), runs); String alice = jwt.generateToken(5L, "alice");
            String id = reserve(http, alice); String bob = jwt.generateToken(6L, "bob");
            http.perform(post("/api/chat/runs/" + id + "/cancel").header("Authorization", "Bearer " + bob))
                    .andExpect(jsonPath("$.data.status").value("not_found"));
            assertEquals("running", runs.start(5L, id).status());
            for (int i = 0; i < 2; i++) http.perform(post("/api/chat/runs/" + id + "/cancel").header("Authorization", "Bearer " + alice))
                    .andExpect(jsonPath("$.data.status").value("stopped"));
        }
    }

    @Test void anonymousRunAndCancelRequestsAreRejectedWithoutStartingGeneration() throws Exception {
        try (var runs = new ChatRunRegistry(300000)) {
            var http = http(service(Flux.never()), runs);
            http.perform(post("/api/chat/runs")).andExpect(status().isUnauthorized());
            http.perform(post("/api/chat/runs/unknown/cancel")).andExpect(status().isUnauthorized());
            assertEquals(0, requests.get());
        }
    }

    @Test void successfullyCompletedStreamKeepsTheFullAnswerWithoutAStopMarker() {
        service(Flux.just("complete")).streamAsk(5L, "q", token -> {}, refs -> {});
        assertEquals(List.of("user:q", "assistant:complete"), saved); assertEquals(1, memories.get());
    }

    private final JwtUtil jwt = new JwtUtil("fixture-only-secret-key-for-chat-cancellation-tests");
    private MockMvc http(ChatService service, ChatRunRegistry runs) {
        var controller = new ChatController(service, mock(RateLimitService.class), mock(ChatQuotaService.class), new ObjectMapper(), runs);
        return MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new JwtAuthenticationFilter(jwt)).build();
    }
    private String reserve(MockMvc http, String token) throws Exception {
        String response = http.perform(post("/api/chat/runs").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200)).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(response).path("data").path("runId").asText();
    }

    private ChatServiceImpl service(Flux<String> stream) {
        var generation = mock(GenerationService.class);
        when(generation.generateStream(any(), any())).thenReturn(Flux.defer(() -> {
            requests.incrementAndGet(); return stream;
        }));
        var retrieval = mock(RetrievalService.class);
        when(retrieval.retrieveTopK(anyString())).thenAnswer(call -> {
            if (UserContext.getUserId() != null) retrievalUser.set(UserContext.getUserId());
            return List.of();
        });
        var prompt = mock(PromptService.class);
        when(prompt.buildChatPrompt(anyString(), anyList(), anyList(), anyList())).thenReturn("prompt");
        var memory = mock(LongTermMemoryService.class);
        when(memory.recall(anyLong(), anyString(), anyInt())).thenReturn(List.of());
        doAnswer(invocation -> { memories.incrementAndGet(); return null; }).when(memory).remember(anyLong(), anyString());
        ConversationHistoryService history = new ConversationHistoryService() {
            public List<Map<String, String>> getHistory(Long id) { return List.of(); }
            public void append(Long id, String role, String content) { saved.add(role + ":" + content); }
            public void clear(Long id) { saved.clear(); }
        };
        return new ChatServiceImpl(retrieval, prompt, generation, history, mock(WebSearchTool.class),
                memory, mock(TokenUsageService.class), mock(FunctionCallingService.class));
    }
}
