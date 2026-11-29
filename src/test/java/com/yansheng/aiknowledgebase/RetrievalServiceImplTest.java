package com.yansheng.aiknowledgebase;


import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.impl.RetrievalServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RetrievalServiceImplTest {

    private VectorSearchService vectorSearchService;
    private RerankService rerankService;
    @SuppressWarnings("unchecked")
    private RedisTemplate<String, Object> redisTemplate;
    @SuppressWarnings("unchecked")
    private ValueOperations<String, Object> valueOperations;
    private ChunkMapper chunkMapper;
    private FileMapper fileMapper;
    private OutlineMapper outlineMapper;
    private RetrievalServiceImpl retrievalService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        vectorSearchService = mock(VectorSearchService.class);
        rerankService = mock(RerankService.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        chunkMapper = mock(ChunkMapper.class);
        fileMapper = mock(FileMapper.class);
        outlineMapper = mock(OutlineMapper.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        retrievalService = new RetrievalServiceImpl(vectorSearchService, rerankService, redisTemplate, chunkMapper, fileMapper, outlineMapper);
        // 因为 @Value 注入的字段在纯 new 出来的对象里不会自动赋值，手动塞进去
        ReflectionTestUtils.setField(retrievalService, "topK", 3);
        ReflectionTestUtils.setField(retrievalService, "similarityThreshold", 0.35);
        ReflectionTestUtils.setField(retrievalService, "rerankEnabled", false);
        ReflectionTestUtils.setField(retrievalService, "hybridEnabled", true);
        ReflectionTestUtils.setField(retrievalService, "treeBoostEnabled", false);
    }

    @Test
    void shouldFilterOutResultsAboveThreshold() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        // 构造 5 条候选:score 有高有低。mock 顺序模拟 DashVector 真实行为(按距离升序返回)——
        // 兜底排序不整体重排(混合池两路 score 语义相反),顺序依赖上游有序性
        List<SearchResult> mockResults = Arrays.asList(
                new SearchResult(4L, 4L, "内容D", 0.05), // 相关,最相似
                new SearchResult(1L, 1L, "内容A", 0.10), // 相关
                new SearchResult(3L, 3L, "内容C", 0.20), // 相关
                new SearchResult(2L, 2L, "内容B", 0.50), // 不相关，应被过滤
                new SearchResult(5L, 5L, "内容E", 0.90)  // 完全不相关，应被过滤
        );

        when(valueOperations.get(anyString())).thenReturn(null); // 缓存未命中
        when(vectorSearchService.searchForUser(eq("测试查询"), anyInt(), eq(7L))).thenReturn(mockResults);

        List<SearchResult> result = retrievalService.retrieveTopK("测试查询");

        // 验证：只剩 3 条低于阈值 0.35 的（D、A、C），保持上游升序
        assertEquals(3, result.size());
        assertEquals(4L, result.get(0).getChunkId()); // score=0.05，最相关，排第一
        assertEquals(1L, result.get(1).getChunkId()); // score=0.10
        assertEquals(3L, result.get(2).getChunkId()); // score=0.20
    }

    @Test
    void shouldReturnFewerThanTopKWhenNotEnoughRelevantResults() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        // 只有 1 条低于阈值，验证"宁缺毋滥"逻辑：不会硬凑够 topK=3
        List<SearchResult> mockResults = Arrays.asList(
                new SearchResult(1L, 1L, "内容A", 0.10),
                new SearchResult(2L, 2L, "内容B", 0.80),
                new SearchResult(3L, 3L, "内容C", 0.90)
        );

        when(valueOperations.get(anyString())).thenReturn(null); // 缓存未命中
        when(vectorSearchService.searchForUser(eq("怪问题"), anyInt(), eq(7L))).thenReturn(mockResults);

        List<SearchResult> result = retrievalService.retrieveTopK("怪问题");

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getChunkId());
    }

    @Test
    void shouldFillFileNamesForReferences() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        // 引用面板展示出处:检索出口统一填充 fileName;同 fileId 只查一次
        List<SearchResult> mockResults = Arrays.asList(
                new SearchResult(1L, 1L, "内容A", 0.10),
                new SearchResult(1L, 2L, "内容A2", 0.20), // 同文件第二个 chunk
                new SearchResult(2L, 3L, "内容B", 0.30)
        );
        FileEntity f1 = new FileEntity();
        f1.setId(1L);
        f1.setFileName("RAG笔记.md");
        FileEntity f2 = new FileEntity();
        f2.setId(2L);
        f2.setFileName("Java基础.pdf");

        when(valueOperations.get(anyString())).thenReturn(null);
        when(vectorSearchService.searchForUser(eq("测试"), anyInt(), eq(7L))).thenReturn(mockResults);
        when(fileMapper.selectById(1L)).thenReturn(f1);
        when(fileMapper.selectById(2L)).thenReturn(f2);

        List<SearchResult> result = retrievalService.retrieveTopK("测试");

        assertEquals(3, result.size());
        assertEquals("RAG笔记.md", result.get(0).getFileName());
        assertEquals("RAG笔记.md", result.get(1).getFileName()); // 同文件复用一次查询
        assertEquals("Java基础.pdf", result.get(2).getFileName());
        verify(fileMapper, times(1)).selectById(1L);
    }

    @Test
    void shouldRejectUnauthenticatedRetrieveWithoutGlobalVectorSearch() {
        UserContext.remove();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> retrievalService.retrieveTopK("测试查询"));
        assertEquals("用户未登录", ex.getMessage());
        verify(vectorSearchService, never()).search(anyString(), anyInt());
    }

    @Test
    void shouldHitCacheWithoutCallingVectorSearch() {
        // 缓存命中:直接返回缓存结果,不再走 embedding/检索/重排
        List<SearchResult> cached = List.of(new SearchResult(9L, 19L, "缓存内容", 0.01),
                new SearchResult(9L, 29L, "同一文件的第二段", 0.02));
        cached.get(0).setFileName("old cached name");
        UserEntity user = new UserEntity(); user.setId(9L); UserContext.set(user);
        FileEntity owned = new FileEntity(); owned.setId(9L); owned.setUserId(9L);
        when(fileMapper.selectById(9L)).thenReturn(owned); // The current name may legitimately be null.
        when(valueOperations.get(anyString())).thenReturn(cached);
        when(valueOperations.get("retrieval:generation:9")).thenReturn("test-generation");

        List<SearchResult> result = retrievalService.retrieveTopK("测试查询");

        verify(vectorSearchService, never()).search(anyString(), anyInt());
        verify(vectorSearchService, never()).searchForUser(anyString(), anyInt(), anyLong());
        verifyNoInteractions(rerankService);
        verify(chunkMapper, never()).selectByFullText(anyLong(), anyString(), anyInt());
        verify(fileMapper, times(1)).selectById(9L);
        assertEquals(List.of(19L, 29L), result.stream().map(SearchResult::getChunkId).toList());
        assertEquals(List.of(0.01, 0.02), result.stream().map(SearchResult::getScore).toList());
        assertNull(result.get(0).getFileName());
    }

    @AfterEach
    void clearUser() { UserContext.remove(); }

    @Test
    void shouldScopeSearchByUserWhenLoggedIn() {
        // 登录用户:检索必须走"按用户过滤"路径(防横向越权)
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        try {
            when(valueOperations.get(anyString())).thenReturn(null);
            when(vectorSearchService.searchForUser(eq("测试查询"), anyInt(), eq(7L)))
                    .thenReturn(List.of(new SearchResult(1L, 1L, "内容A", 0.1)));

            retrievalService.retrieveTopK("测试查询");

            verify(vectorSearchService).searchForUser(eq("测试查询"), anyInt(), eq(7L));
            verify(vectorSearchService, never()).search(anyString(), anyInt());
        } finally {
            UserContext.remove();
        }
    }

    @Test
    void shouldMergeBm25ResultsWhenHybridEnabled() {
        // 混合检索:登录用户 + 向量有结果 → BM25 并入(精确匹配兜底)
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        try {
            when(valueOperations.get(anyString())).thenReturn(null);
            when(vectorSearchService.searchForUser(eq("AIFLOWTEST2026"), anyInt(), eq(7L)))
                    .thenReturn(List.of(new SearchResult(1L, 1L, "向量内容", 0.1)));
            // BM25 召回一条向量没召回的(专有名词场景)
            when(chunkMapper.selectByFullText(eq(7L), eq("AIFLOWTEST2026"), anyInt()))
                    .thenReturn(List.of(new SearchResult(2L, 2L, "精确匹配内容", 12.0)));

            List<SearchResult> result = retrievalService.retrieveTopK("AIFLOWTEST2026");

            verify(chunkMapper).selectByFullText(eq(7L), eq("AIFLOWTEST2026"), anyInt());
            // 合并后应同时包含向量路和 BM25 路结果
            assertTrue(result.stream().anyMatch(r -> r.getChunkId() == 1L));
            assertTrue(result.stream().anyMatch(r -> r.getChunkId() == 2L));
        } finally {
            UserContext.remove();
        }
    }

    @Test
    void shouldKeepMergeOrderInFallbackSorting() {
        // 兜底排序(无重排):混合池保持"向量段(距离升序)+ BM25 段(相关度降序)"合并顺序,
        // 不整体按 score 排——两路语义相反(距离 vs 相关度),整体升序会把 BM25 高相关度错排到后面
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        try {
            when(valueOperations.get(anyString())).thenReturn(null);
            // 向量段:上游保证距离升序(0.10 < 0.30)
            when(vectorSearchService.searchForUser(eq("混合查询"), anyInt(), eq(7L)))
                    .thenReturn(Arrays.asList(
                            new SearchResult(1L, 1L, "向量近", 0.10),
                            new SearchResult(2L, 2L, "向量远", 0.30)));
            // BM25 段:SQL 保证相关度降序;score 数值故意远大于向量距离,验证段间不互相干扰
            when(chunkMapper.selectByFullText(eq(7L), eq("混合查询"), anyInt()))
                    .thenReturn(List.of(new SearchResult(3L, 3L, "BM25 强命中", 15.0)));

            List<SearchResult> result = retrievalService.retrieveTopK("混合查询");

            // 期望顺序:向量段在前(1,2),BM25 段补充在后(3)——而不是按数值混排
            assertEquals(3, result.size());
            assertEquals(1L, result.get(0).getChunkId());
            assertEquals(2L, result.get(1).getChunkId());
            assertEquals(3L, result.get(2).getChunkId());
        } finally {
            UserContext.remove();
        }
    }

    @Test
    void shouldTruncateToTopKInFallbackSorting() {
        // 兜底排序数量截断语义保留:候选多于 topK=3 时只留前 3
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);
        try {
            when(valueOperations.get(anyString())).thenReturn(null);
            when(vectorSearchService.searchForUser(eq("超长召回"), anyInt(), eq(7L)))
                    .thenReturn(Arrays.asList(
                            new SearchResult(1L, 1L, "a", 0.05),
                            new SearchResult(2L, 2L, "b", 0.10),
                            new SearchResult(3L, 3L, "c", 0.20),
                            new SearchResult(4L, 4L, "d", 0.30)));
            when(chunkMapper.selectByFullText(anyLong(), anyString(), anyInt())).thenReturn(List.of());

            List<SearchResult> result = retrievalService.retrieveTopK("超长召回");

            assertEquals(3, result.size());
            assertEquals(1L, result.get(0).getChunkId());
            assertEquals(3L, result.get(2).getChunkId());
        } finally {
            UserContext.remove();
        }
    }
}
