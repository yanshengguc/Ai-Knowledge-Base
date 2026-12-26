package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.common.tool.Tool;
import com.yansheng.aiknowledgebase.common.tool.ToolRegistry;
import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.ToolTraceEvent;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.impl.ChatServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.FunctionCallingServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.PromptServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.RetrievalServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WebSearchTool;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ParentChildAndAgentStreamTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void cleanup() {
        Thread.interrupted();
        UserContext.remove();
    }

    private static void login(Long userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("u" + userId);
        UserContext.set(user);
    }

    private static ChunkEntity chunk(Long id, Long fileId, int index, String content) {
        ChunkEntity c = new ChunkEntity();
        c.setId(id);
        c.setFileId(fileId);
        c.setChunkIndex(index);
        c.setContent(content);
        return c;
    }

    private RetrievalServiceImpl newRetrievalService(
            VectorSearchService vectors,
            RetrievalCacheVisibilityTest.StatefulRedis redis,
            ChunkMapper chunks,
            FileMapper files) {
        RetrievalServiceImpl retrieval = new RetrievalServiceImpl(
                vectors, mock(RerankService.class), redis.template, chunks, files, mock(OutlineMapper.class));
        ReflectionTestUtils.setField(retrieval, "topK", 3);
        ReflectionTestUtils.setField(retrieval, "similarityThreshold", 0.5);
        ReflectionTestUtils.setField(retrieval, "rerankEnabled", false);
        ReflectionTestUtils.setField(retrieval, "hybridEnabled", false);
        ReflectionTestUtils.setField(retrieval, "treeBoostEnabled", false);
        return retrieval;
    }

    @Test
    void coldAndCachedRetrievalHydrateParentChildContextWithoutMutatingContentOrJson() throws Exception {
        login(7L);
        VectorSearchService vectors = mock(VectorSearchService.class);
        RetrievalCacheVisibilityTest.StatefulRedis redis = new RetrievalCacheVisibilityTest.StatefulRedis();
        ChunkMapper chunks = mock(ChunkMapper.class);
        FileMapper files = mock(FileMapper.class);
        RetrievalServiceImpl retrieval = newRetrievalService(vectors, redis, chunks, files);

        String raw500 = "核心切片A".repeat(100);
        assertEquals(500, raw500.length());

        when(vectors.searchForUser(eq("父子上下文"), anyInt(), eq(7L)))
                .thenReturn(List.of(new SearchResult(10L, 102L, raw500, 0.1)));
        when(chunks.selectByIds(List.of(102L)))
                .thenReturn(List.of(chunk(102L, 10L, 1, raw500)));

        FileEntity file10 = new FileEntity();
        file10.setId(10L);
        file10.setUserId(7L);
        file10.setFileName("architecture.md");
        when(files.selectById(10L)).thenReturn(file10);

        List<ChunkMapper.FileChunkPair> expectedPairs = List.of(
                new ChunkMapper.FileChunkPair(10L, 0),
                new ChunkMapper.FileChunkPair(10L, 2));
        when(chunks.selectByFileChunkPairs(eq(7L), argThat(pairs ->
                pairs != null && pairs.size() == 2 && pairs.containsAll(expectedPairs))))
                .thenReturn(List.of(
                        chunk(101L, 10L, 0, "前文邻居内容"),
                        chunk(103L, 10L, 2, "后文邻居内容")));

        // 1. Cold retrieval path
        List<SearchResult> cold = retrieval.retrieveTopK("父子上下文");
        assertEquals(1, cold.size());
        SearchResult coldItem = cold.get(0);
        assertEquals(raw500, coldItem.getContent());
        assertEquals(1, coldItem.getChunkIndex());
        assertNotNull(coldItem.getExpandedContent());
        assertTrue(coldItem.getExpandedContent().contains("前文邻居内容"));
        assertTrue(coldItem.getExpandedContent().contains(raw500));
        assertTrue(coldItem.getExpandedContent().contains("后文邻居内容"));

        // JSON serialization omits @JsonIgnore expandedContent
        String json = objectMapper.writeValueAsString(coldItem);
        JsonNode node = objectMapper.readTree(json);
        assertFalse(node.has("expandedContent"));
        assertEquals(raw500, node.path("content").asText());
        assertFalse(json.contains("前文邻居内容"));

        // 2. Redis cache hit path (expandedContent was @JsonIgnore'd in Redis, must rehydrate!)
        clearInvocations(vectors, chunks, files);
        List<SearchResult> hot = retrieval.retrieveTopK("父子上下文");
        assertEquals(1, hot.size());
        SearchResult hotItem = hot.get(0);
        assertEquals(raw500, hotItem.getContent());
        assertNotNull(hotItem.getExpandedContent());
        assertTrue(hotItem.getExpandedContent().contains("前文邻居内容"));
        assertTrue(hotItem.getExpandedContent().contains(raw500));
        assertTrue(hotItem.getExpandedContent().contains("后文邻居内容"));
        verifyNoInteractions(vectors);
        verify(chunks, never()).selectByIds(anyList());
        verify(chunks, times(1)).selectByFileChunkPairs(eq(7L), anyList());
    }

    @Test
    void expandedContentTrimsNeighborsWithin1100CharsWhilePreservingFullCurrent() {
        login(7L);
        VectorSearchService vectors = mock(VectorSearchService.class);
        RetrievalCacheVisibilityTest.StatefulRedis redis = new RetrievalCacheVisibilityTest.StatefulRedis();
        ChunkMapper chunks = mock(ChunkMapper.class);
        FileMapper files = mock(FileMapper.class);
        RetrievalServiceImpl retrieval = newRetrievalService(vectors, redis, chunks, files);

        String prev500 = "PREV_HEAD" + "前".repeat(478) + "PREV_TAIL_END"; // 9 + 478 + 13 = 500
        String cur500 = "CUR_START" + "中".repeat(483) + "CUR_END!";       // 9 + 483 + 8 = 500
        String next500 = "NEXT_HEAD_START" + "后".repeat(476) + "NEXT_TAIL"; // 15 + 476 + 9 = 500
        assertEquals(500, prev500.length());
        assertEquals(500, cur500.length());
        assertEquals(500, next500.length());

        SearchResult hit = new SearchResult(10L, 102L, cur500, 0.1);
        hit.setChunkIndex(2);
        when(vectors.searchForUser(eq("长切片裁剪"), anyInt(), eq(7L))).thenReturn(List.of(hit));
        FileEntity f = new FileEntity();
        f.setId(10L);
        f.setUserId(7L);
        when(files.selectById(10L)).thenReturn(f);
        when(chunks.selectByFileChunkPairs(eq(7L), anyList()))
                .thenReturn(List.of(
                        chunk(101L, 10L, 1, prev500),
                        chunk(103L, 10L, 3, next500)));

        List<SearchResult> results = retrieval.retrieveTopK("长切片裁剪");
        SearchResult item = results.get(0);

        assertEquals(cur500, item.getContent());
        String expanded = item.getExpandedContent();
        assertNotNull(expanded);
        assertTrue(expanded.length() <= 1100, "expanded length was " + expanded.length());
        assertTrue(expanded.contains(cur500), "full current chunk must be preserved");
        assertTrue(expanded.contains("PREV_TAIL_END"), "tail of prev must be preserved");
        assertTrue(expanded.contains("NEXT_HEAD_START"), "head of next must be preserved");
        assertFalse(expanded.contains("PREV_HEAD"), "far head of prev should be trimmed");
        assertFalse(expanded.contains("NEXT_TAIL"), "far tail of next should be trimmed");
    }

    @Test
    void emptyResultsNullChunkIndexAndDbExceptionAreHandledGracefully() {
        login(7L);
        VectorSearchService vectors = mock(VectorSearchService.class);
        RetrievalCacheVisibilityTest.StatefulRedis redis = new RetrievalCacheVisibilityTest.StatefulRedis();
        ChunkMapper chunks = mock(ChunkMapper.class);
        FileMapper files = mock(FileMapper.class);
        RetrievalServiceImpl retrieval = newRetrievalService(vectors, redis, chunks, files);

        // 1. Empty retrieval -> zero neighbor lookup
        when(vectors.searchForUser(eq("空结果"), anyInt(), eq(7L))).thenReturn(List.of());
        assertTrue(retrieval.retrieveTopK("空结果").isEmpty());
        verify(chunks, never()).selectByFileChunkPairs(anyLong(), anyList());

        // 2. chunkIndex == null -> zero neighbor lookup
        when(vectors.searchForUser(eq("无索引"), anyInt(), eq(7L)))
                .thenReturn(List.of(new SearchResult(10L, 102L, "仅正文", 0.1)));
        when(chunks.selectByIds(anyList())).thenReturn(List.of());
        List<SearchResult> noIndex = retrieval.retrieveTopK("无索引");
        assertEquals(1, noIndex.size());
        assertNull(noIndex.get(0).getExpandedContent());
        verify(chunks, never()).selectByFileChunkPairs(anyLong(), anyList());

        // 3. chunkIndex == 0 only requests (fileId, 1), and DB exception degrades silently
        SearchResult zeroHit = new SearchResult(10L, 100L, "首切片正文", 0.1);
        zeroHit.setChunkIndex(0);
        when(vectors.searchForUser(eq("异常降级"), anyInt(), eq(7L))).thenReturn(List.of(zeroHit));
        when(chunks.selectByFileChunkPairs(eq(7L), eq(List.of(new ChunkMapper.FileChunkPair(10L, 1)))))
                .thenThrow(new RuntimeException("DB connection lost"));

        List<SearchResult> degraded = assertDoesNotThrow(() -> retrieval.retrieveTopK("异常降级"));
        assertEquals(1, degraded.size());
        assertEquals("首切片正文", degraded.get(0).getContent());
        assertNull(degraded.get(0).getExpandedContent());
    }

    private static ChatResponse textChunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static ChatResponse usageChunk(int promptTokens, int completionTokens) {
        Usage usage = new Usage() {
            @Override public Integer getPromptTokens() { return promptTokens; }
            @Override public Integer getCompletionTokens() { return completionTokens; }
            @Override public Integer getTotalTokens() { return promptTokens + completionTokens; }
            @Override public Object getNativeUsage() { return null; }
        };
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().usage(usage).build();
        return new ChatResponse(List.of(), metadata);
    }

    private static ChatResponse toolCallChunk(String id, String name, String args) {
        AssistantMessage msg = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", name, args)))
                .build();
        return new ChatResponse(List.of(new Generation(msg)));
    }

    @Test
    void agentStreamZeroToolCallsStreamsChunksInRealTimeAndRecordsUsage() {
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.getAllTools()).thenReturn(List.of());
        TokenUsageService usageService = mock(TokenUsageService.class);

        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(
                textChunk("第"),
                textChunk("一"),
                textChunk("句"),
                usageChunk(120, 45)
        ));

        FunctionCallingServiceImpl service = new FunctionCallingServiceImpl(
                model, registry, objectMapper, usageService, 5);

        List<String> tokens = new ArrayList<>();
        List<ToolTraceEvent> tools = new ArrayList<>();
        String answer = service.execute(7L, "你好", tokens::add, tools::add, new ChatRun());

        assertEquals("第一句", answer);
        assertEquals(List.of("第", "一", "句"), tokens);
        assertTrue(tools.isEmpty());
        verify(model, times(1)).stream(any(Prompt.class));
        verify(model, never()).call(any(Prompt.class));
        verify(usageService, times(1)).recordChat(7L, 120L, 45L);
    }

    @Test
    void agentStreamToolCallRoundMergesToolsExecutesAndStreamsFinalRound() {
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        ToolRegistry registry = mock(ToolRegistry.class);
        Tool calcTool = new Tool() {
            @Override public String getToolName() { return "calc"; }
            @Override public String getToolDescription() { return "calculator"; }
            @Override public String getInputSchema() { return "{\"type\":\"object\",\"properties\":{\"x\":{\"type\":\"integer\"}}}"; }
            @Override public String execute(Map<String, Object> params) { return "42"; }
        };
        when(registry.getAllTools()).thenReturn(List.of(calcTool));
        TokenUsageService usageService = mock(TokenUsageService.class);

        AtomicInteger round = new AtomicInteger(0);
        when(model.stream(any(Prompt.class))).thenAnswer(inv -> {
            if (round.getAndIncrement() == 0) {
                return Flux.just(
                        toolCallChunk("tc-1", "calc", "{\"x\":1}"),
                        usageChunk(50, 10)
                );
            }
            return Flux.just(
                    textChunk("答案"),
                    textChunk("是42"),
                    usageChunk(80, 20)
            );
        });

        FunctionCallingServiceImpl service = new FunctionCallingServiceImpl(
                model, registry, objectMapper, usageService, 5);

        List<String> tokens = new ArrayList<>();
        List<ToolTraceEvent> tools = new ArrayList<>();
        String answer = service.execute(7L, "算一下", tokens::add, tools::add, new ChatRun());

        assertEquals("答案是42", answer);
        assertEquals(List.of("答案", "是42"), tokens);
        assertEquals(1, tools.size());
        assertEquals(1, tools.get(0).step());
        assertEquals("calc", tools.get(0).tool());
        verify(model, times(2)).stream(any(Prompt.class));
        verify(model, never()).call(any(Prompt.class));
        verify(usageService).recordChat(7L, 50L, 10L);
        verify(usageService).recordChat(7L, 80L, 20L);
    }

    @Test
    void agentStreamCancelImmediatelyDisposesUpstreamFluxAndThrowsCancellation() throws Exception {
        OpenAiChatModel model = mock(OpenAiChatModel.class);
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.getAllTools()).thenReturn(List.of());
        TokenUsageService usageService = mock(TokenUsageService.class);

        AtomicReference<FluxSink<ChatResponse>> sinkRef = new AtomicReference<>();
        CountDownLatch subscribed = new CountDownLatch(1);
        CountDownLatch disposed = new CountDownLatch(1);
        when(model.stream(any(Prompt.class))).thenReturn(
                Flux.<ChatResponse>create(sink -> {
                    sinkRef.set(sink);
                    subscribed.countDown();
                }).doOnCancel(disposed::countDown));

        FunctionCallingServiceImpl service = new FunctionCallingServiceImpl(
                model, registry, objectMapper, usageService, 5);

        ChatRun run = new ChatRun();
        List<String> tokens = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstToken = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> future = pool.submit(() -> service.execute(7L, "长问题", tok -> {
                tokens.add(tok);
                firstToken.countDown();
            }, evt -> { }, run));

            assertTrue(subscribed.await(2, TimeUnit.SECONDS));
            sinkRef.get().next(textChunk("半截"));
            assertTrue(firstToken.await(2, TimeUnit.SECONDS));

            run.cancel();
            assertTrue(disposed.await(2, TimeUnit.SECONDS), "upstream Flux must be cancelled immediately");
            ExecutionException ex = assertThrows(ExecutionException.class, () -> future.get(2, TimeUnit.SECONDS));
            assertInstanceOf(CancellationException.class, ex.getCause());
            assertEquals(List.of("半截"), tokens);
            verifyNoInteractions(usageService);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void chatServiceStreamAskWithAgentDoesNotDuplicateStreamedTokensAndSavesPartialOnCancel() throws Exception {
        var retrieval = mock(com.yansheng.aiknowledgebase.service.RetrievalService.class);
        when(retrieval.retrieveWithMeta(anyString(), isNull()))
                .thenReturn(new com.yansheng.aiknowledgebase.vo.RetrievalOutcome(
                        List.of(), new com.yansheng.aiknowledgebase.vo.RetrievalMeta()));
        var memory = mock(LongTermMemoryService.class);
        when(memory.recall(anyLong(), anyString(), anyInt())).thenReturn(List.of());
        List<String> savedHistory = Collections.synchronizedList(new ArrayList<>());
        ConversationHistoryService history = new ConversationHistoryService() {
            @Override public List<Map<String, String>> getHistory(Long userId) { return List.of(); }
            @Override public void append(Long userId, String role, String content) { savedHistory.add(role + ":" + content); }
            @Override public void clear(Long userId) { savedHistory.clear(); }
        };

        OpenAiChatModel model = mock(OpenAiChatModel.class);
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.getAllTools()).thenReturn(List.of());
        FunctionCallingServiceImpl fc = new FunctionCallingServiceImpl(
                model, registry, objectMapper, mock(TokenUsageService.class), 5);

        ChatServiceImpl chatService = new ChatServiceImpl(
                retrieval, new PromptServiceImpl(), mock(GenerationService.class), history,
                mock(WebSearchTool.class), memory, mock(TokenUsageService.class), fc);

        // 1. Normal streaming: tokens arrive once, no duplicate final emission
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(textChunk("你"), textChunk("好")));
        List<String> pushedTokens = new ArrayList<>();
        AtomicInteger doneCalls = new AtomicInteger();
        chatService.streamAskWithAgent(7L, "打招呼", pushedTokens::add, evt -> { }, refs -> doneCalls.incrementAndGet());

        assertEquals(List.of("你", "好"), pushedTokens);
        assertEquals(1, doneCalls.get());
        assertEquals(List.of("user:打招呼", "assistant:你好"), savedHistory);
        verify(memory, times(1)).remember(eq(7L), contains("你好"));

        // 2. Cancelled mid-stream: preserves partial answer with stop marker and never writes memory
        savedHistory.clear();
        clearInvocations(memory);
        AtomicReference<FluxSink<ChatResponse>> sinkRef = new AtomicReference<>();
        CountDownLatch subscribed = new CountDownLatch(1);
        CountDownLatch firstToken = new CountDownLatch(1);
        when(model.stream(any(Prompt.class))).thenReturn(Flux.create(sink -> {
            sinkRef.set(sink);
            subscribed.countDown();
        }));

        ChatRun run = new ChatRun();
        List<String> partialTokens = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> future = pool.submit(() -> chatService.streamAskWithAgent(7L, "问题", tok -> {
                partialTokens.add(tok);
                firstToken.countDown();
            }, evt -> { }, refs -> { }, run));

            assertTrue(subscribed.await(2, TimeUnit.SECONDS));
            sinkRef.get().next(textChunk("半截内容"));
            assertTrue(firstToken.await(2, TimeUnit.SECONDS));
            run.cancel();

            future.get(2, TimeUnit.SECONDS);
            assertEquals(List.of("半截内容"), partialTokens);
            assertEquals(List.of("user:问题", "assistant:半截内容\n\n[用户已停止生成]"), savedHistory);
            verify(memory, never()).remember(anyLong(), anyString());
        } finally {
            pool.shutdownNow();
        }
    }
}
