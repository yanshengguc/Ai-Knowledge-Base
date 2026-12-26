package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.controller.ChatController;
import com.yansheng.aiknowledgebase.entity.ChatResponse;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.PromptService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.impl.ChatServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.GenerationServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.RetrievalServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WebSearchTool;
import com.yansheng.aiknowledgebase.utils.HttpRetryUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.RetrievalMeta;
import com.yansheng.aiknowledgebase.vo.RetrievalOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.HttpServerErrorException;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

class QueryRewriteAndMetaTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void cleanup() {
        Thread.interrupted();
        UserContext.remove();
    }

    private static void login(Long userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("user" + userId);
        UserContext.set(user);
    }

    private record ChatHarness(
            ChatServiceImpl chatService,
            RetrievalService retrievalService,
            PromptService promptService,
            GenerationService generationService,
            ConversationHistoryService historyService,
            WebSearchTool webSearchTool,
            LongTermMemoryService memoryService,
            TokenUsageService tokenUsageService
    ) {
    }

    private ChatHarness newHarness() {
        RetrievalService retrieval = mock(RetrievalService.class);
        PromptService prompt = mock(PromptService.class);
        GenerationService generation = mock(GenerationService.class);
        ConversationHistoryService history = mock(ConversationHistoryService.class);
        WebSearchTool webSearch = mock(WebSearchTool.class);
        LongTermMemoryService memory = mock(LongTermMemoryService.class);
        TokenUsageService tokenUsage = mock(TokenUsageService.class);
        FunctionCallingService fc = mock(FunctionCallingService.class);

        when(prompt.buildChatPrompt(anyString(), anyList(), anyList())).thenReturn("built-prompt");
        when(prompt.buildChatPrompt(anyString(), anyList(), anyList(), anyList())).thenReturn("built-prompt");
        when(memory.recall(anyLong(), anyString(), anyInt())).thenReturn(List.of());
        when(generation.generate(anyString(), any())).thenReturn("main-answer");

        ChatServiceImpl chatService = new ChatServiceImpl(
                retrieval, prompt, generation, history, webSearch, memory, tokenUsage, fc);
        return new ChatHarness(chatService, retrieval, prompt, generation, history, webSearch, memory, tokenUsage);
    }

    @Test
    void generationServiceWithSystemUsesCustomPromptWithoutRetriesAndReportsUsage() {
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        HttpRetryUtil retryUtil = mock(HttpRetryUtil.class);
        GenerationServiceImpl service = new GenerationServiceImpl(chatModel, retryUtil);

        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(15);
        when(usage.getCompletionTokens()).thenReturn(8);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().usage(usage).build();
        org.springframework.ai.chat.model.ChatResponse modelResp =
                new org.springframework.ai.chat.model.ChatResponse(
                        List.of(new Generation(new AssistantMessage("Redis 哨兵选举流程是什么？"))), metadata);
        when(chatModel.call(any(Prompt.class))).thenReturn(modelResp);

        AtomicReference<String> usageCapture = new AtomicReference<>();
        String result = service.generateWithSystem("你是改写助手", "它怎么选主？",
                (p, c) -> usageCapture.set(p + ":" + c));

        assertEquals("Redis 哨兵选举流程是什么？", result);
        assertEquals("15:8", usageCapture.get());
        verifyNoInteractions(retryUtil);

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        String fullText = promptCaptor.getValue().getInstructions().get(0).getText();
        assertEquals("你是改写助手", fullText);
        assertFalse(fullText.contains("知识库中未找到相关信息"));

        // 5xx failure fails in single call without 3-attempt retry
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "err", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8));
        assertThrows(RuntimeException.class, () -> service.generateWithSystem("sys", "user", null));
        verify(chatModel, times(2)).call(any(Prompt.class));
        verifyNoInteractions(retryUtil);
    }

    @Test
    void skipsRewriteWhenHistoryEmptyOrQuestionStandaloneAndLong() {
        ChatHarness h = newHarness();
        when(h.retrievalService().retrieveWithMeta(anyString(), isNull()))
                .thenReturn(new RetrievalOutcome(List.of(), new RetrievalMeta()));

        // Case 1: empty history + short question -> no rewrite
        when(h.historyService().getHistory(1L)).thenReturn(List.of());
        h.chatService().ask(1L, "它是什么？");

        // Case 2: non-empty history + standalone long question (> 28 chars, <= 120 chars, no cue words)
        when(h.historyService().getHistory(1L)).thenReturn(List.of(
                Map.of("role", "user", "content", "聊一下数据库索引"),
                Map.of("role", "assistant", "content", "B+树常用于范围查询")));
        String longStandalone = "Spring Boot 中 BeanPostProcessor 与 InitializingBean 的完整执行顺序是什么？";
        assertTrue(longStandalone.length() > 28 && longStandalone.length() <= 120);
        h.chatService().ask(1L, longStandalone);

        // Case 3: English substring false-positive guard ("unit" contains "it", no word-boundary match)
        String englishStandalone = "Please explain Spring Boot unit component initialization lifecycle clearly.";
        assertTrue(englishStandalone.length() > 28 && englishStandalone.length() <= 120);
        h.chatService().ask(1L, englishStandalone);

        // Case 4: > 120 chars -> skipped
        String overMax = "为什么" + "测试".repeat(65);
        assertTrue(overMax.length() > 120);
        h.chatService().ask(1L, overMax);

        verify(h.generationService(), never()).generateWithSystem(anyString(), anyString(), any());
    }

    @Test
    void rewritesFollowUpWithRecentTwoRoundsAndKeepsOriginalInPromptHistoryAndMemory() {
        ChatHarness h = newHarness();
        List<Map<String, String>> sixMessages = List.of(
                Map.of("role", "user", "content", "最早轮次问题-不应进入改写"),
                Map.of("role", "assistant", "content", "最早轮次回答-不应进入改写"),
                Map.of("role", "user", "content", "什么是 Redis 哨兵机制？"),
                Map.of("role", "assistant", "content", "Redis Sentinel 负责主从监控与故障转移。"),
                Map.of("role", "user", "content", "它怎么判断主节点下线？"),
                Map.of("role", "assistant", "content", "通过主观下线和客观下线投票。"));
        when(h.historyService().getHistory(7L)).thenReturn(sixMessages);

        when(h.generationService().generateWithSystem(anyString(), anyString(), any()))
                .thenAnswer(inv -> {
                    BiConsumer<Long, Long> onUsage = inv.getArgument(2);
                    onUsage.accept(12L, 6L);
                    return "  \"Redis 哨兵机制触发故障转移的详细步骤是什么？\"\n ";
                });

        RetrievalMeta rawMeta = new RetrievalMeta(2, 1, true, 0, 1, false, 1, 18L, null);
        List<SearchResult> hits = List.of(new SearchResult(11L, 101L, "Sentinel failover steps", 0.12));
        when(h.retrievalService().retrieveWithMeta("Redis 哨兵机制触发故障转移的详细步骤是什么？", List.of(9L)))
                .thenReturn(new RetrievalOutcome(hits, rawMeta));
        when(h.webSearchTool().execute(anyMap())).thenReturn("web result");

        String originalQuestion = "它的故障转移流程能详细说说吗？";
        ChatResponse response = h.chatService().ask(7L, originalQuestion, true, List.of(9L));

        // Rewrite prompt only contains last 2 rounds (4 messages)
        ArgumentCaptor<String> rewritePromptCap = ArgumentCaptor.forClass(String.class);
        verify(h.generationService()).generateWithSystem(anyString(), rewritePromptCap.capture(), any());
        String sentRewritePrompt = rewritePromptCap.getValue();
        assertFalse(sentRewritePrompt.contains("最早轮次问题-不应进入改写"));
        assertTrue(sentRewritePrompt.contains("什么是 Redis 哨兵机制？"));
        assertTrue(sentRewritePrompt.contains("通过主观下线和客观下线投票。"));

        // Retrieval & web search receive rewritten query
        verify(h.retrievalService()).retrieveWithMeta("Redis 哨兵机制触发故障转移的详细步骤是什么？", List.of(9L));
        verify(h.webSearchTool()).execute(Map.of("query", "Redis 哨兵机制触发故障转移的详细步骤是什么？"));

        // Prompt, history, memory retain original question
        verify(h.promptService()).buildChatPrompt(eq(originalQuestion), eq(hits), eq(sixMessages));
        verify(h.historyService()).append(7L, "user", originalQuestion);
        verify(h.historyService()).append(7L, "assistant", "main-answer");
        verify(h.memoryService()).remember(eq(7L), argThat(m -> m.startsWith("用户问过：" + originalQuestion)));
        verify(h.tokenUsageService()).recordChat(7L, 12L, 6L);

        // RetrievalMeta carries rewrittenQuery
        assertNotNull(response.getRetrievalMeta());
        assertEquals("Redis 哨兵机制触发故障转移的详细步骤是什么？", response.getRetrievalMeta().getRewrittenQuery());
        assertEquals(2, response.getRetrievalMeta().getVectorHits());
        assertEquals(1, response.getRetrievalMeta().getBm25Hits());

        // Long follow-up with English word-boundary cue triggers rewrite too
        doReturn("Compare Redis Sentinel and Redis Cluster architecture differences")
                .when(h.generationService()).generateWithSystem(anyString(), anyString(), any());
        when(h.retrievalService().retrieveWithMeta("Compare Redis Sentinel and Redis Cluster architecture differences", null))
                .thenReturn(new RetrievalOutcome(List.of(), new RetrievalMeta()));
        ChatResponse enResp = h.chatService().ask(7L, "Can you elaborate on the former vs Cluster?", false, null);
        assertEquals("Compare Redis Sentinel and Redis Cluster architecture differences",
                enResp.getRetrievalMeta().getRewrittenQuery());
    }

    @Test
    void fallsBackToOriginalQuestionWhenRewriteFailsOrReturnsInvalidOutput() {
        ChatHarness h = newHarness();
        when(h.historyService().getHistory(3L)).thenReturn(List.of(
                Map.of("role", "user", "content", "什么是 Kafka？"),
                Map.of("role", "assistant", "content", "分布式消息队列")));
        when(h.retrievalService().retrieveWithMeta(anyString(), isNull()))
                .thenReturn(new RetrievalOutcome(List.of(), new RetrievalMeta()));

        String q = "它如何保证消息不丢失？";
        List<String> invalidOutputs = List.of("   \n\"\"  ", "知识库中未找到相关信息", "x".repeat(201));

        // Exception fallback
        when(h.generationService().generateWithSystem(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("timeout"));
        ChatResponse errResp = h.chatService().ask(3L, q);
        assertNull(errResp.getRetrievalMeta().getRewrittenQuery());
        verify(h.retrievalService(), times(1)).retrieveWithMeta(q, null);

        // Blank / refusal / oversized outputs fallback
        for (String bad : invalidOutputs) {
            doReturn(bad).when(h.generationService()).generateWithSystem(anyString(), anyString(), any());
            ChatResponse r = h.chatService().ask(3L, q);
            assertNull(r.getRetrievalMeta().getRewrittenQuery());
        }
        verify(h.retrievalService(), times(4)).retrieveWithMeta(q, null);
    }

    @Test
    void cancelledBeforeOrDuringRewriteThrowsCancellationWithoutGenerationOrHistory() {
        ChatHarness h = newHarness();
        when(h.historyService().getHistory(5L)).thenReturn(List.of(
                Map.of("role", "user", "content", "上文"),
                Map.of("role", "assistant", "content", "回答")));

        // 1) Interrupted before streamAsk
        Thread.currentThread().interrupt();
        assertThrows(CancellationException.class,
                () -> h.chatService().streamAsk(5L, "它是什么？", tok -> {}, refs -> {}));
        Thread.interrupted();
        verify(h.generationService(), never()).generateWithSystem(anyString(), anyString(), any());
        verify(h.generationService(), never()).generateStream(anyString(), any());
        verify(h.historyService(), never()).append(anyLong(), anyString(), anyString());

        // 2) Cancelled during rewrite call
        ChatRun run = new ChatRun();
        when(h.generationService().generateWithSystem(anyString(), anyString(), any()))
                .thenAnswer(inv -> {
                    run.cancel();
                    throw new RuntimeException("interrupted");
                });
        assertThrows(CancellationException.class,
                () -> h.chatService().streamAsk(5L, "它是什么？", tok -> {}, refs -> {}, false, run));
        verify(h.generationService(), never()).generateStream(anyString(), any());
        verify(h.historyService(), never()).append(anyLong(), anyString(), anyString());
        verify(h.memoryService(), never()).remember(anyLong(), anyString());
    }

    @Test
    void retrievalServiceImplCollectsRealRetrievalMetaIncludingCacheHitAndEmptyScope() {
        login(7L);
        VectorSearchService vectorSearch = mock(VectorSearchService.class);
        RerankService rerank = mock(RerankService.class);
        RetrievalCacheVisibilityTest.StatefulRedis redis = new RetrievalCacheVisibilityTest.StatefulRedis();
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        OutlineMapper outlineMapper = mock(OutlineMapper.class);

        RetrievalServiceImpl retrieval = new RetrievalServiceImpl(
                vectorSearch, rerank, redis.template, chunkMapper, fileMapper, outlineMapper);
        retrieval.setKnowledgeMapper(knowledgeMapper);
        ReflectionTestUtils.setField(retrieval, "topK", 3);
        ReflectionTestUtils.setField(retrieval, "similarityThreshold", 0.4);
        ReflectionTestUtils.setField(retrieval, "rerankEnabled", true);
        ReflectionTestUtils.setField(retrieval, "hybridEnabled", true);
        ReflectionTestUtils.setField(retrieval, "treeBoostEnabled", false);

        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L, 20L))).thenReturn(2L);
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(10L, 20L))).thenReturn(List.of(101L));
        FileEntity f101 = new FileEntity();
        f101.setId(101L);
        f101.setUserId(7L);
        f101.setFileName("guide.md");
        when(fileMapper.selectById(101L)).thenReturn(f101);

        SearchResult v1 = new SearchResult(101L, 1L, "vec-1", 0.15);
        SearchResult v2 = new SearchResult(101L, 2L, "vec-2-too-far", 0.85);
        SearchResult b1 = new SearchResult(101L, 3L, "bm25-1", 9.5);
        when(vectorSearch.searchForUser(eq("索引原理"), anyInt(), eq(7L), eq(List.of(101L))))
                .thenReturn(List.of(v1, v2));
        when(chunkMapper.selectByFullTextInFiles(eq(7L), eq("索引原理"), anyInt(), eq(List.of(101L))))
                .thenReturn(List.of(b1));
        when(rerank.rerank(eq("索引原理"), anyList(), eq(3))).thenReturn(new java.util.ArrayList<>(List.of(v1, b1)));

        // First call: live pipeline
        RetrievalOutcome first = retrieval.retrieveWithMeta("索引原理", List.of(20L, 10L));
        assertEquals(2, first.results().size());
        RetrievalMeta m1 = first.meta();
        assertEquals(1, m1.getVectorHits());
        assertEquals(1, m1.getBm25Hits());
        assertTrue(m1.isReranked());
        assertEquals(0, m1.getTreeBoostHits());
        assertEquals(2, m1.getFinalCount());
        assertFalse(m1.isCacheHit());
        assertEquals(2, m1.getScopedCount());
        assertTrue(m1.getElapsedMs() >= 0);

        // Second call: cache hit
        RetrievalOutcome second = retrieval.retrieveWithMeta("索引原理", List.of(10L, 20L));
        assertEquals(2, second.results().size());
        RetrievalMeta m2 = second.meta();
        assertTrue(m2.isCacheHit());
        assertEquals(2, m2.getFinalCount());
        assertEquals(2, m2.getScopedCount());
        assertTrue(m2.getElapsedMs() >= 0);
        verify(vectorSearch, times(1)).searchForUser(anyString(), anyInt(), eq(7L), anyList());

        // Empty file scope
        when(knowledgeMapper.countOwnedByIds(7L, List.of(30L))).thenReturn(1L);
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(30L))).thenReturn(List.of());
        RetrievalOutcome empty = retrieval.retrieveWithMeta("索引原理", List.of(30L));
        assertTrue(empty.results().isEmpty());
        assertEquals(0, empty.meta().getFinalCount());
        assertEquals(1, empty.meta().getScopedCount());
        assertFalse(empty.meta().isCacheHit());
    }

    @Test
    void chatControllerStreamEmitsMetaAndRefsEventsAndFallsBackWhenRetrieveWithMetaReturnsNull() throws Exception {
        RetrievalService mockRetrieval = mock(RetrievalService.class);
        // Simulate legacy test stub: only retrieveTopK is stubbed, retrieveWithMeta returns null on Mockito mock
        when(mockRetrieval.retrieveTopK("Redis Sentinel leader election"))
                .thenReturn(List.of(new SearchResult(1L, 10L, "Sentinel election", 0.1)));

        PromptService prompt = mock(PromptService.class);
        when(prompt.buildChatPrompt(anyString(), anyList(), anyList(), anyList())).thenReturn("prompt");

        GenerationService generation = mock(GenerationService.class);
        when(generation.generateWithSystem(anyString(), anyString(), any()))
                .thenReturn("Redis Sentinel leader election");
        when(generation.generateStream(eq("prompt"), any()))
                .thenReturn(Flux.just("answer"));

        ConversationHistoryService history = mock(ConversationHistoryService.class);
        when(history.getHistory(27L)).thenReturn(List.of(
                Map.of("role", "user", "content", "介绍一下 Redis Sentinel"),
                Map.of("role", "assistant", "content", "负责高可用监控")));

        LongTermMemoryService memory = mock(LongTermMemoryService.class);
        when(memory.recall(eq(27L), anyString(), anyInt())).thenReturn(List.of());

        ChatServiceImpl realChatService = new ChatServiceImpl(
                mockRetrieval, prompt, generation, history, mock(WebSearchTool.class),
                memory, mock(TokenUsageService.class), mock(FunctionCallingService.class));

        try (ChatRunRegistry runs = new ChatRunRegistry(300000)) {
            ChatController controller = new ChatController(
                    realChatService, mock(RateLimitService.class), mock(ChatQuotaService.class), objectMapper, runs);
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

            UserEntity user = new UserEntity();
            user.setId(27L);
            user.setUsername("learner");
            UserContext.set(user);
            String runId = runs.reserve(27L).id();

            MvcResult initial = mvc.perform(post("/api/chat/stream")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"message\":\"它怎么选主？\",\"runId\":\"" + runId + "\"}"))
                    .andExpect(request().asyncStarted())
                    .andReturn();
            initial.getAsyncResult(5000);
            String sseBody = mvc.perform(asyncDispatch(initial)).andReturn()
                    .getResponse().getContentAsString(StandardCharsets.UTF_8).replace("\r\n", "\n");

            assertTrue(sseBody.contains("event:run\n"), sseBody);
            assertTrue(sseBody.contains("event:meta\n"), sseBody);
            assertTrue(sseBody.contains("event:token\ndata: answer\n\n"), sseBody);
            assertTrue(sseBody.contains("event:refs\n"), sseBody);

            // Parse event:meta payload JSON
            int metaIdx = sseBody.indexOf("event:meta\n");
            int dataStart = sseBody.indexOf("data:", metaIdx) + 5;
            int dataEnd = sseBody.indexOf("\n\n", dataStart);
            JsonNode metaJson = objectMapper.readTree(sseBody.substring(dataStart, dataEnd).trim());
            assertEquals("Redis Sentinel leader election", metaJson.path("rewrittenQuery").asText());
            assertEquals(1, metaJson.path("finalCount").asInt());

            // Verify ChatRun cancellation guard on emitMeta
            ChatRun cancelledRun = new ChatRun();
            AtomicInteger metaCalls = new AtomicInteger();
            cancelledRun.onMeta(m -> metaCalls.incrementAndGet());
            cancelledRun.cancel();
            cancelledRun.emitMeta(new RetrievalMeta());
            assertEquals(0, metaCalls.get());
        }
    }
}
