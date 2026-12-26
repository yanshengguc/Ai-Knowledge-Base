package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.controller.ChatController;
import com.yansheng.aiknowledgebase.dto.ChatDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.ChatService;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.PromptService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.ChatServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.FileSearchServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.PromptServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.RetrievalServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.VectorSearchServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WebSearchTool;
import com.yansheng.aiknowledgebase.util.RetrievalScopeContext;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatScopeAndInlineCitationTest {

    private VectorSearchService vectorSearchService;
    private RerankService rerankService;
    private RetrievalCacheVisibilityTest.StatefulRedis redis;
    private ChunkMapper chunkMapper;
    private FileMapper fileMapper;
    private KnowledgeMapper knowledgeMapper;
    private OutlineMapper outlineMapper;
    private RetrievalServiceImpl retrievalService;

    @BeforeEach
    void setUp() {
        vectorSearchService = mock(VectorSearchService.class);
        rerankService = mock(RerankService.class);
        redis = new RetrievalCacheVisibilityTest.StatefulRedis();
        chunkMapper = mock(ChunkMapper.class);
        fileMapper = mock(FileMapper.class);
        knowledgeMapper = mock(KnowledgeMapper.class);
        outlineMapper = mock(OutlineMapper.class);

        retrievalService = new RetrievalServiceImpl(
                vectorSearchService, rerankService, redis.template, chunkMapper, fileMapper, outlineMapper);
        retrievalService.setKnowledgeMapper(knowledgeMapper);
        ReflectionTestUtils.setField(retrievalService, "topK", 3);
        ReflectionTestUtils.setField(retrievalService, "similarityThreshold", 0.35);
        ReflectionTestUtils.setField(retrievalService, "rerankEnabled", false);
        ReflectionTestUtils.setField(retrievalService, "hybridEnabled", true);
        ReflectionTestUtils.setField(retrievalService, "treeBoostEnabled", false);

        login(7L);
    }

    @AfterEach
    void tearDown() {
        RetrievalScopeContext.clear();
        UserContext.remove();
    }

    private static void login(Long userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("u" + userId);
        UserContext.set(user);
    }

    @Test
    void invalidKnowledgeIdsAreRejectedFailClosed() {
        assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("q", Arrays.asList(10L, null)));
        assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("q", List.of(0L)));
        assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("q", List.of(-5L)));

        List<Long> fiftyOne = LongStream.rangeClosed(1, 51).boxed().toList();
        assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("q", fiftyOne));

        verifyNoInteractions(knowledgeMapper, fileMapper, vectorSearchService, chunkMapper, outlineMapper);

        // Controller boundary also rejects invalid knowledgeIds before touching rateLimit/chatQuota/chatService
        ChatService chatService = mock(ChatService.class);
        RateLimitService rateLimit = mock(RateLimitService.class);
        ChatQuotaService quota = mock(ChatQuotaService.class);
        ChatRunRegistry runs = mock(ChatRunRegistry.class);
        ChatController controller = new ChatController(chatService, rateLimit, quota, new ObjectMapper(), runs);

        ChatDTO invalidDto = new ChatDTO();
        invalidDto.setMessage("hello");
        invalidDto.setKnowledgeIds(Arrays.asList(1L, 0L));
        assertThrows(BusinessException.class, () -> controller.chat(invalidDto));
        assertThrows(BusinessException.class, () -> controller.stream(invalidDto));
        verifyNoInteractions(rateLimit, quota, chatService, runs);
    }

    @Test
    void crossUserOrMissingKnowledgeIdsRejectedWithoutFallback() {
        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L, 20L))).thenReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("secret", List.of(20L, 10L)));
        assertEquals("无权访问指定知识条目", ex.getMessage());

        // Missing KnowledgeMapper also fails closed when scoped
        RetrievalServiceImpl unwired = new RetrievalServiceImpl(
                vectorSearchService, rerankService, redis.template, chunkMapper, fileMapper, outlineMapper);
        ReflectionTestUtils.setField(unwired, "topK", 3);
        ReflectionTestUtils.setField(unwired, "similarityThreshold", 0.35);
        BusinessException unwiredEx = assertThrows(BusinessException.class,
                () -> unwired.retrieveTopK("secret", List.of(10L)));
        assertEquals("无权访问指定知识条目", unwiredEx.getMessage());

        verifyNoInteractions(fileMapper, vectorSearchService, chunkMapper, outlineMapper);
    }

    @Test
    void emptyFileScopeReturnsEmptyListWithoutGlobalFallback() {
        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L))).thenReturn(1L);
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(10L))).thenReturn(List.of());

        List<SearchResult> results = retrievalService.retrieveTopK("任何问题", List.of(10L));

        assertTrue(results.isEmpty());
        verifyNoInteractions(vectorSearchService, chunkMapper, outlineMapper);
    }

    @Test
    void scopedRetrievalIsolatesVectorBm25TreeBoostAndCacheKeys() {
        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L, 20L))).thenReturn(2L);
        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L))).thenReturn(1L);
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(10L, 20L)))
                .thenReturn(List.of(101L, 102L));
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(10L)))
                .thenReturn(List.of(101L));

        FileEntity f101 = new FileEntity(); f101.setId(101L); f101.setUserId(7L); f101.setFileName("book1.md");
        FileEntity f102 = new FileEntity(); f102.setId(102L); f102.setUserId(7L); f102.setFileName("book2.md");
        when(fileMapper.selectById(101L)).thenReturn(f101);
        when(fileMapper.selectById(102L)).thenReturn(f102);

        when(vectorSearchService.searchForUser(eq("并发"), anyInt(), eq(7L), eq(List.of(101L, 102L))))
                .thenReturn(List.of(
                        new SearchResult(101L, 1L, "book1 内容", 0.10),
                        new SearchResult(999L, 99L, "越界文件应过滤", 0.05)));
        when(chunkMapper.selectByFullTextInFiles(eq(7L), eq("并发"), anyInt(), eq(List.of(101L, 102L))))
                .thenReturn(List.of(new SearchResult(102L, 2L, "book2 BM25", 8.0)));

        // First query: [20, 10]
        List<SearchResult> first = retrievalService.retrieveTopK("并发", List.of(20L, 10L));
        assertEquals(List.of(1L, 2L), first.stream().map(SearchResult::getChunkId).toList());
        assertFalse(first.stream().anyMatch(r -> Long.valueOf(999L).equals(r.getFileId())));
        verify(vectorSearchService, never()).searchForUser(anyString(), anyInt(), anyLong());
        verify(chunkMapper, never()).selectByFullText(anyLong(), anyString(), anyInt());

        // Second query: [10, 20] must hit normalized cache key without re-querying vector/BM25
        List<SearchResult> second = retrievalService.retrieveTopK("并发", List.of(10L, 20L));
        assertEquals(List.of(1L, 2L), second.stream().map(SearchResult::getChunkId).toList());
        verify(vectorSearchService, times(1)).searchForUser(eq("并发"), anyInt(), eq(7L), eq(List.of(101L, 102L)));

        // Unscoped query must NOT reuse [10,20] cache; uses sc=all
        when(vectorSearchService.searchForUser(eq("并发"), anyInt(), eq(7L)))
                .thenReturn(List.of(new SearchResult(999L, 99L, "全库内容", 0.05)));
        when(chunkMapper.selectByFullText(eq(7L), eq("并发"), anyInt())).thenReturn(List.of());
        List<SearchResult> unscoped = retrievalService.retrieveTopK("并发", null);
        assertEquals(List.of(99L), unscoped.stream().map(SearchResult::getChunkId).toList());

        // Single-book query must NOT reuse [10,20] or sc=all cache
        when(vectorSearchService.searchForUser(eq("并发"), anyInt(), eq(7L), eq(List.of(101L))))
                .thenReturn(List.of(new SearchResult(101L, 1L, "仅book1", 0.10)));
        when(chunkMapper.selectByFullTextInFiles(eq(7L), eq("并发"), anyInt(), eq(List.of(101L))))
                .thenReturn(List.of());
        List<SearchResult> singleBook = retrievalService.retrieveTopK("并发", List.of(10L));
        assertEquals(List.of(1L), singleBook.stream().map(SearchResult::getChunkId).toList());

        assertTrue(redis.expiring.stream().anyMatch(k -> k.contains(":sc=all:")));
        assertEquals(3, redis.expiring.size(), "all / [10,20] / [10] should occupy 3 distinct cache keys");

        // Tree boost enabled: anchors from foreign files (fileId=999) are dropped after DB lookup
        ReflectionTestUtils.setField(retrievalService, "treeBoostEnabled", true);
        when(outlineMapper.selectNodeIdsByUserKeywords(eq(7L), anyList(), anyInt())).thenReturn(List.of(50L));
        when(outlineMapper.selectChunkIdsByNodeIds(List.of(50L))).thenReturn(List.of(888L, 777L));
        when(chunkMapper.selectSearchResultsByIds(eq(7L), anyList())).thenReturn(List.of(
                new SearchResult(999L, 888L, "其他书锚定", null),
                new SearchResult(101L, 777L, "本书锚定", null)));
        List<SearchResult> boosted = retrievalService.retrieveTopK("并发", List.of(10L));
        assertEquals(777L, boosted.get(0).getChunkId());
        assertFalse(boosted.stream().anyMatch(r -> Long.valueOf(888L).equals(r.getChunkId())));
    }

    @Test
    @SuppressWarnings("unchecked")
    void vectorSearchService4ArgFiltersByScopedFileIdsAndVerifiesRows() {
        EmbeddingService embeddingService = mock(EmbeddingService.class);
        VectorStoreService vectorStoreService = mock(VectorStoreService.class);
        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenReturn(null);
        when(embeddingService.embed("test")).thenReturn(new float[]{1.0f, 0.0f});

        VectorSearchServiceImpl svc = new VectorSearchServiceImpl(
                embeddingService, vectorStoreService, redisTemplate, fileMapper);
        svc.setChunkMapper(chunkMapper);

        // Empty scopedFileIds -> immediate empty list without vector/embedding calls
        assertTrue(svc.searchForUser("test", 5, 7L, List.of()).isEmpty());
        verifyNoInteractions(embeddingService, vectorStoreService, fileMapper);

        // Scoped [101, 102] -> filter expression uses scoped IDs and post-DB check drops 999
        when(vectorStoreService.search(any(), eq(5), eq("file_id = 101 OR file_id = 102")))
                .thenReturn(List.of(
                        new SearchResult(101L, 11L, "old", 0.12),
                        new SearchResult(999L, 12L, "leak", 0.05)));
        when(chunkMapper.selectSearchResultsByIds(eq(7L), anyList())).thenReturn(List.of(
                new SearchResult(101L, 11L, "scoped content", null),
                new SearchResult(999L, 12L, "other book content", null)));

        List<SearchResult> results = svc.searchForUser("test", 5, 7L, List.of(101L, 102L));
        assertEquals(1, results.size());
        assertEquals(101L, results.get(0).getFileId());
        assertEquals("scoped content", results.get(0).getContent());
        verify(fileMapper, never()).selectFileIdsByUserId(anyLong());
    }

    @Test
    void fileSearchAndAgentContextPropagateAndAlwaysCleanScope() {
        FileSearchServiceImpl fileSearch = new FileSearchServiceImpl(vectorSearchService, new ObjectMapper());
        when(vectorSearchService.searchForUser("JVM", 5, 7L, List.of(101L)))
                .thenReturn(List.of(new SearchResult(101L, 1L, "scoped snippet", 0.1)));

        RetrievalScopeContext.setScopedFileIds(List.of(101L));
        String scopedJson = fileSearch.execute(Map.of("query", "JVM"));
        assertTrue(scopedJson.contains("\"fileId\":101"));
        verify(vectorSearchService).searchForUser("JVM", 5, 7L, List.of(101L));
        verify(vectorSearchService, never()).searchForUser("JVM", 5, 7L);

        RetrievalScopeContext.setScopedFileIds(List.of());
        assertEquals("{\"results\":[]}", fileSearch.execute(Map.of("query", "JVM")));
        RetrievalScopeContext.clear();

        // ChatServiceImpl.streamAskWithAgent binds RetrievalScopeContext during execute and clears in finally
        RetrievalService mockRetrieval = mock(RetrievalService.class);
        when(mockRetrieval.retrieveTopK("q", List.of(10L))).thenReturn(List.of());
        GenerationService generation = mock(GenerationService.class);
        ConversationHistoryService history = mock(ConversationHistoryService.class);
        when(history.getHistory(7L)).thenReturn(List.of());
        LongTermMemoryService memory = mock(LongTermMemoryService.class);
        when(memory.recall(eq(7L), anyString(), anyInt())).thenReturn(List.of());
        FunctionCallingService fc = mock(FunctionCallingService.class);
        AtomicReference<List<Long>> capturedScope = new AtomicReference<>();
        when(fc.execute(eq(7L), anyString(), any(), any(), any())).thenAnswer(inv -> {
            capturedScope.set(RetrievalScopeContext.getScopedFileIds());
            return "answer";
        });
        when(knowledgeMapper.countOwnedByIds(7L, List.of(10L))).thenReturn(1L);
        when(knowledgeMapper.selectCatalogByUserIdAndIds(7L, List.of(10L), 30)).thenReturn(List.of(
                Map.of("id", 10L, "title", "选定书目A", "category", "分类", "fileCount", 1)));
        when(fileMapper.selectFileIdsByUserIdAndKnowledgeIds(7L, List.of(10L))).thenReturn(List.of(101L));

        ChatServiceImpl chatService = new ChatServiceImpl(
                mockRetrieval, new PromptServiceImpl(), generation, history,
                mock(WebSearchTool.class), memory, mock(TokenUsageService.class), fc);
        chatService.setKnowledgeMapper(knowledgeMapper);
        chatService.setFileMapper(fileMapper);

        chatService.streamAskWithAgent(7L, "q", tok -> {}, evt -> {}, refs -> {}, new ChatRun(), List.of(10L));
        assertEquals(List.of(101L), capturedScope.get());
        assertNull(RetrievalScopeContext.getScopedFileIds(), "ThreadLocal scope must be cleared after agent completes");

        ArgumentCaptor<String> promptCap = ArgumentCaptor.forClass(String.class);
        verify(fc).execute(eq(7L), promptCap.capture(), any(), any(), any());
        assertTrue(promptCap.getValue().contains("选定书目A"));
        verify(knowledgeMapper, never()).selectCatalogByUserId(anyLong(), anyInt());

        // Even if execute throws, finally clears RetrievalScopeContext
        when(fc.execute(eq(7L), anyString(), any(), any(), any())).thenThrow(new RuntimeException("boom"));
        chatService.streamAskWithAgent(7L, "q", tok -> {}, evt -> {}, refs -> {}, new ChatRun(), List.of(10L));
        assertNull(RetrievalScopeContext.getScopedFileIds(), "ThreadLocal scope must be cleared even on exception");
    }

    @Test
    void promptAndWebSearchSupportInlineCitationsSafely() {
        PromptServiceImpl promptService = new PromptServiceImpl();
        String withRefs = promptService.buildChatPrompt(
                "什么是索引？",
                List.of(new SearchResult(1L, 1L, "倒排索引", 0.1), new SearchResult(2L, 2L, "向量索引", 0.2)),
                List.of(),
                List.of());
        assertTrue(withRefs.contains("[1]"));
        assertTrue(withRefs.contains("[2]"));
        assertTrue(withRefs.contains("1~2"));
        assertTrue(withRefs.contains("不要写[来源:资料N]"));

        String withoutRefs = promptService.buildChatPrompt("问题", List.of(), List.of(), List.of());
        assertTrue(withoutRefs.contains("不要在回答中生成[1]"));

        // WebSearch context wording preserves knowledge-base [1][2] citation instruction
        RetrievalService mockRetrieval = mock(RetrievalService.class);
        when(mockRetrieval.retrieveTopK("q", List.of(10L)))
                .thenReturn(List.of(new SearchResult(101L, 1L, "资料片段", 0.1)));
        GenerationService generation = mock(GenerationService.class);
        when(generation.generate(anyString(), any())).thenReturn("ok");
        ConversationHistoryService history = mock(ConversationHistoryService.class);
        when(history.getHistory(7L)).thenReturn(List.of());
        WebSearchTool webSearch = mock(WebSearchTool.class);
        when(webSearch.execute(anyMap())).thenReturn("最新网页结果");

        ChatServiceImpl chatService = new ChatServiceImpl(
                mockRetrieval, promptService, generation, history, webSearch,
                mock(LongTermMemoryService.class), mock(TokenUsageService.class), mock(FunctionCallingService.class));
        chatService.ask(7L, "q", true, List.of(10L));

        ArgumentCaptor<String> sentPrompt = ArgumentCaptor.forClass(String.class);
        verify(generation).generate(sentPrompt.capture(), any());
        assertTrue(sentPrompt.getValue().contains("引用【参考资料】内容时仍按前述 [1]、[2] 规则标注"));
    }
}
