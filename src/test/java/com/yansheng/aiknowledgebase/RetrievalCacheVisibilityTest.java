package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.config.RedisConfig;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Offline: real retrieval and write services; only database, vector, OSS and Redis transport are controlled. */
class RetrievalCacheVisibilityTest {
    private final ChunkMapper chunks = mock(ChunkMapper.class);
    private final FileMapper files = mock(FileMapper.class);
    private final KnowledgeMapper knowledge = mock(KnowledgeMapper.class);
    private final OutlineMapper outlines = mock(OutlineMapper.class);
    private final DocumentService documents = mock(DocumentService.class);
    private final OssService oss = mock(OssService.class);
    private final VectorStoreService vectorStore = mock(VectorStoreService.class);
    private final VectorSearchService vectors = mock(VectorSearchService.class);
    private final StatefulRedis redis = new StatefulRedis();
    private final AtomicReference<String> source = new AtomicReference<>("old");
    private final AtomicInteger reads = new AtomicInteger();
    private final LocalTransactions transactions = new LocalTransactions();
    private RetrievalServiceImpl retrieval;
    private KnowledgeServiceImpl knowledgeService;
    private FileServiceImpl fileService;
    private OutlineIndexServiceImpl outlineService;
    private FileEntity file;
    private FileOperationClaimTest.Store operations;

    @BeforeEach void setup() {
        login(1L);
        retrieval = new RetrievalServiceImpl(vectors, mock(RerankService.class), redis.template, chunks, files, outlines);
        ReflectionTestUtils.setField(retrieval, "topK", 3);
        ReflectionTestUtils.setField(retrieval, "similarityThreshold", 0.5);
        knowledgeService = new KnowledgeServiceImpl(knowledge, files, chunks, vectorStore, documents, redis.template);
        fileService = new FileServiceImpl(documents, oss, knowledge, files, chunks, Runnable::run, retrieval, vectorStore);
        outlineService = new OutlineIndexServiceImpl(outlines, chunks, files, knowledge, oss, transactions);
        // Exercise Spring's dependency injection, keeping the legacy constructors usable by callers.
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("retrievalService", retrieval);
        operations=new FileOperationClaimTest.Store(files,new java.util.LinkedHashMap<>());
        beans.registerSingleton("fileOperationClaims",operations.ops);fileService.setFileOperations(operations.ops);
        AutowiredAnnotationBeanPostProcessor injection = new AutowiredAnnotationBeanPostProcessor();
        injection.setBeanFactory(beans);
        injection.processInjection(knowledgeService);
        injection.processInjection(outlineService);
        KnowledgeEntity k = new KnowledgeEntity(); k.setId(10L); k.setUserId(1L); k.setAuthor("owner");
        when(knowledge.selectById(10L)).thenReturn(k);
        when(knowledge.delete(10L)).thenReturn(1);
        when(knowledge.update(any())).thenReturn(1);
        file = new FileEntity(); file.setId(7L); file.setKnowledgeId(10L); file.setUserId(1L);
        operations.rows.put(7L,file);
        file.setFileName("note.md"); file.setStatus("SUCCESS"); file.setFileUrl("memory://note");
        when(files.selectFileByKnowledgeId(10L)).thenReturn(List.of(file));
        when(vectors.searchForUser(any(), anyInt(), anyLong())).thenAnswer(call -> snapshot());
        when(vectors.search(any(), anyInt())).thenAnswer(call -> snapshot());
        doAnswer(call -> { FileEntity note=call.getArgument(0);note.setId(8L);operations.rows.put(8L,FileOperationClaimTest.copy(note));return null; }).when(files).saveFile(any());
        when(outlines.insertNodes(anyList())).thenAnswer(call -> {
            List<OutlineNodeEntity> nodes = call.getArgument(0);
            for (int i = 0; i < nodes.size(); i++) nodes.get(i).setId(100L + i);
            source.set("new"); return nodes.size();
        });
    }

    @AfterEach void cleanup() { UserContext.remove(); }

    private static void login(Long id) {
        UserEntity user = new UserEntity(); user.setId(id); user.setUsername("owner"); UserContext.set(user);
    }
    private List<SearchResult> snapshot() {
        reads.incrementAndGet();
        Long user = UserContext.getUserId();
        return operations.rows.values().stream()
                .filter(row -> user == null || user.equals(row.getUserId()))
                .map(FileEntity::getId).sorted().limit(1)
                .map(id -> new SearchResult(id, id * 10, source.get(), 0.1)).toList();
    }
    private String query() { return retrieval.retrieveTopK("query").get(0).getContent(); }
    private void warm() { assertEquals("old", query()); assertEquals("old", query()); assertEquals(1, reads.get()); }
    private void fresh() { assertEquals("new", query()); assertEquals("new", query()); assertEquals(2, reads.get()); }

    @Test void repeatQueryHitsSerializedCacheAndInvalidationIsUserScoped() {
        addSource(22L, 2L, 20L);
        warm(); login(2L); assertEquals("old", query());
        source.set("new"); retrieval.invalidate(1L);
        assertEquals("old", query()); login(1L); assertEquals("new", query()); assertEquals(3, reads.get());
    }

    private void addSource(long fileId, long userId, long knowledgeId) {
        FileEntity row = new FileEntity(); row.setId(fileId); row.setUserId(userId); row.setKnowledgeId(knowledgeId);
        operations.rows.put(fileId, row);
    }

    private void replaceWarmResult(List<?> results) {
        assertEquals(1, redis.expiring.size());
        String key = redis.expiring.iterator().next();
        redis.values.put(key, redis.serializer.serialize(new ArrayList<>(results)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"deleted", "foreign", "unavailable", "missingId", "nullEntry", "legacyString"})
    void oneUnverifiableCachedSourceRerunsTheWholeQuery(String invalid) {
        warm();
        SearchResult stale = new SearchResult(91L, 910L, "stale body", 0.1);
        stale.setFileName("name cached before deletion");
        Object suspect = stale;
        switch (invalid) {
            case "deleted" -> { /* file 91 no longer exists */ }
            case "foreign" -> addSource(91L, 2L, 20L);
            case "unavailable" -> doThrow(new IllegalStateException("point read unavailable")).when(files).selectById(91L);
            case "missingId" -> stale.setFileId(null);
            case "nullEntry" -> suspect = null;
            case "legacyString" -> suspect = "older cached item";
            default -> throw new AssertionError(invalid);
        }
        replaceWarmResult(Arrays.asList(new SearchResult(7L, 70L, "previous rank", 0.1), suspect));
        addSource(12L, 1L, 10L);
        doAnswer(call -> {
            reads.incrementAndGet();
            return List.of(new SearchResult(12L, 120L, "replacement", 0.05),
                    new SearchResult(7L, 70L, "current body", 0.1));
        }).when(vectors).searchForUser(anyString(), anyInt(), eq(1L));
        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("replacement", "current body"),
                    retrieval.retrieveTopK("query").stream().map(SearchResult::getContent).toList());
        }
        assertEquals(2, reads.get(), "one fresh recall replaces the entire cache and the next query hits it");
    }

    @Test void serializedEmptyResultNeedsNoFileOrChunkLookup() {
        warm(); replaceWarmResult(List.of());
        clearInvocations(files, chunks, vectors);
        assertTrue(retrieval.retrieveTopK("query").isEmpty());
        verifyNoInteractions(files, chunks, vectors);
    }

    @Test void oldInFlightRequestCannotRefillTheNewGeneration() throws Exception {
        CountDownLatch captured = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            List<SearchResult> result = snapshot();
            if (reads.get() == 1) { captured.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); }
            return result;
        }).when(vectors).searchForUser(any(), anyInt(), anyLong());
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> old = executor.submit(() -> { login(1L); try { return query(); } finally { UserContext.remove(); } });
            assertTrue(captured.await(5, TimeUnit.SECONDS));
            source.set("new"); retrieval.invalidate(1L);
            assertEquals("new", query());
            release.countDown(); assertEquals("old", old.get(5, TimeUnit.SECONDS));
            assertEquals("new", query()); assertEquals(2, reads.get());
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void evictedGenerationNeverReusesAnOldResultNamespace() {
        warm(); redis.values.keySet().removeIf(k -> !redis.expiring.contains(k));
        source.set("new"); fresh();
    }

    @Test void concurrentInitializationUsesTheWinnerInsteadOfOverwritingIt() {
        redis.competingInitialization = true;
        warm(); source.set("new"); assertEquals("old", query()); assertEquals(1, reads.get());
        assertTrue(redis.values.values().stream().map(redis.serializer::deserialize).anyMatch("winner"::equals));
    }

    @Test void versionReadFailureBypassesBothReadAndWriteCaching() {
        redis.failReads = true; assertEquals("old", query()); source.set("new");
        redis.failReads = false; assertEquals("new", query()); assertEquals(2, reads.get());
    }

    @Test void versionInitializationFailureDoesNotCacheWithAnUnpublishedGeneration() {
        redis.failInitialization = true; assertEquals("old", query()); source.set("new");
        redis.failInitialization = false; assertEquals("new", query()); assertEquals(2, reads.get());
    }

    @Test void anonymousRetrievalDoesNotCreateAnUninvalidatableSharedCache() {
        UserContext.remove();
        BusinessException ex = assertThrows(BusinessException.class, this::query);
        assertEquals("用户未登录", ex.getMessage());
        assertEquals(0, reads.get());
        assertTrue(redis.values.isEmpty());
    }

    @Test void createNoteMakesNewSourceVisible() {
        warm(); doAnswer(call -> { source.set("new"); return null; }).when(documents).indexPlainText(any(), any());
        knowledgeService.createNote(10L, "title", "body", null); fresh();
    }

    @Test void partiallyIndexedNoteStillInvalidatesWhenIndexingThrows() {
        warm(); doAnswer(call -> { source.set("new"); throw new IllegalStateException("partial index"); })
                .when(documents).indexPlainText(any(), any());
        assertThrows(IllegalStateException.class, () -> knowledgeService.createNote(10L, "title", "body", null)); fresh();
    }

    @Test void deleteFileMakesRemainingSourceVisible() {
        addSource(9L, 1L, 11L);
        warm(); doAnswer(call -> { source.set("new"); return 1; }).when(chunks).deleteByFileId(7L);
        fileService.deleteFile(7L); fresh();
    }

    @Test void fileDeletionInvalidatesWhenOptionalOssCleanupFails() {
        addSource(9L, 1L, 11L);
        warm(); doAnswer(call -> { source.set("new"); return 1; }).when(chunks).deleteByFileId(7L);
        doThrow(new IllegalStateException("OSS unavailable")).when(oss).delete(any());
        assertDoesNotThrow(() -> fileService.deleteFile(7L)); fresh();
    }

    @Test void partiallyCleanedVectorsStillInvalidateWhenExternalCleanupThrows() {
        warm(); doAnswer(call -> { source.set("new"); throw new IllegalStateException("partial vector cleanup"); })
                .when(vectorStore).deleteByFileId(7L);
        assertThrows(BusinessException.class, () -> fileService.deleteFile(7L)); fresh();
    }

    @Test void deleteKnowledgeMakesRemainingSourceVisible() {
        addSource(9L, 1L, 11L);
        warm(); doAnswer(call -> { source.set("new"); return 1; }).when(chunks).deleteByFileId(7L);
        knowledgeService.deleteKnowledge(10L); fresh();
    }

    @Test void snapshotConflictRetainsTheNewlyCachedNoteUntilAnExplicitRetry() {
        assertDeletedNoteIsEvicted(true);
    }

    @Test void successfulKnowledgeDeletionCannotServeOldNoteEvenIfCacheInvalidationFails() {
        assertDeletedNoteIsEvicted(false);
    }

    private void assertDeletedNoteIsEvicted(boolean saveAfterSnapshot) {
        operations.rows.clear();
        var parent = new AtomicReference<>(knowledge.selectById(10L));
        doAnswer(call -> parent.get()).when(knowledge).selectById(10L);

        String body = "body of the newly saved note";
        doAnswer(call -> { source.set(call.getArgument(1)); return null; })
                .when(documents).indexPlainText(eq(8L), anyString());
        doAnswer(call -> {
            reads.incrementAndGet();
            FileEntity note = files.selectById(8L);
            if (note == null || knowledge.selectById(note.getKnowledgeId()) == null) return List.of();
            return List.of(new SearchResult(note.getId(), 80L, source.get(), 0.1));
        }).when(vectors).searchForUser(anyString(), anyInt(), eq(1L));

        Runnable saveAndCache = () -> {
            knowledgeService.createNote(10L, "manual note", body, null);
            assertEquals("SUCCESS", files.selectById(8L).getStatus());
            assertEquals(body, query());
            assertEquals(body, query());
            assertEquals(1, reads.get());
        };
        AtomicBoolean firstSnapshot = new AtomicBoolean(true);
        doAnswer(call -> {
            var snapshot = List.copyOf(operations.rows.values());
            if (saveAfterSnapshot && firstSnapshot.getAndSet(false)) {
                assertTrue(snapshot.isEmpty());
                saveAndCache.run();
            }
            return snapshot;
        }).when(files).selectFileByKnowledgeId(10L);
        doAnswer(call -> {
            assertNull(files.selectById(8L), "checked child rows were removed before their parent");
            if (parent.getAndSet(null) == null) return 0;
            return 1;
        }).when(knowledge).delete(10L);

        if (saveAfterSnapshot) {
            BusinessException conflict = assertThrows(BusinessException.class, () -> knowledgeService.deleteKnowledge(10L));
            assertTrue(conflict.getMessage().contains("重试"));
            assertNotNull(knowledge.selectById(10L));
            assertEquals("SUCCESS", files.selectById(8L).getStatus());
            assertEquals(body, query());
        } else {
            saveAndCache.run();
        }
        // Keep exactly the previously serialized body reachable when the writer's invalidation fails.
        String resultKey = redis.expiring.iterator().next();
        byte[] cached = redis.values.get(resultKey).clone();
        byte[] generation = redis.values.get("retrieval:generation:1").clone();
        doThrow(new IllegalStateException("synthetic invalidation failure")).when(redis.ops).set(eq("retrieval:generation:1"), any());
        knowledgeService.deleteKnowledge(10L);
        assertNull(knowledge.selectById(10L));
        assertNull(files.selectById(8L));
        assertArrayEquals(generation, redis.values.get("retrieval:generation:1"));
        assertArrayEquals(cached, redis.values.get(resultKey));
        List<String> hot = retrieval.retrieveTopK("query").stream().map(SearchResult::getContent).toList();
        int firstReadCount = reads.get();
        List<SearchResult> repeated = retrieval.retrieveTopK("query");
        int repeatReadCount = reads.get();
        redis.expiring.forEach(redis.values::remove);
        assertTrue(retrieval.retrieveTopK("query").isEmpty(), "cold query after deletion");
        assertEquals(List.of(), hot, "same user's cached query after deletion");
        assertEquals(2, firstReadCount);
        assertTrue(repeated.isEmpty());
        assertEquals(firstReadCount, repeatReadCount, "empty result was cached under the current generation");
    }

    @Test void partiallyDeletedKnowledgeStillInvalidates() {
        addSource(9L, 1L, 11L);
        warm(); doAnswer(call -> { source.set("new"); return 1; }).when(chunks).deleteByFileId(7L);
        doThrow(new IllegalStateException("later DB write failed")).when(files).deleteByKnowledgeId(10L);
        assertThrows(IllegalStateException.class, () -> knowledgeService.deleteKnowledge(10L)); fresh();
    }

    @Test void metadataAndEmptyKnowledgeDeletionKeepTheSourceCache() {
        file.setKnowledgeId(11L); // The cached source survives in a different knowledge base.
        KnowledgeEntity survivor = new KnowledgeEntity(); survivor.setId(11L); survivor.setUserId(1L);
        when(knowledge.selectById(11L)).thenReturn(survivor);
        warm(); source.set("new");
        KnowledgeUpdateDTO dto = new KnowledgeUpdateDTO(); dto.setTitle("renamed"); dto.setCategory("category"); dto.setContent("description");
        knowledgeService.updateKnowledge(10L, dto);
        when(files.selectFileByKnowledgeId(10L)).thenReturn(List.of()); knowledgeService.deleteKnowledge(10L);
        assertEquals("old", query()); assertEquals(1, reads.get());
    }

    @Test void validationOwnershipAndProcessingRejectionLeaveCacheIntact() {
        warm(); source.set("new"); file.setStatus("PROCESSING");
        assertThrows(BusinessException.class, () -> fileService.deleteFile(7L));
        assertThrows(BusinessException.class, () -> knowledgeService.createNote(10L, "", "body", null));
        KnowledgeEntity other = new KnowledgeEntity(); other.setUserId(2L); other.setAuthor("other");
        when(knowledge.selectById(10L)).thenReturn(other);
        assertThrows(BusinessException.class, () -> fileService.deleteFile(7L));
        assertThrows(BusinessException.class, () -> knowledgeService.deleteKnowledge(10L));
        assertThrows(BusinessException.class, () -> knowledgeService.createNote(10L, "title", "body", null));
        assertEquals("old", query()); assertEquals(1, reads.get());
    }

    @Test void uploadCompletionInvalidatesAfterSourceChange() {
        warm(); doAnswer(call -> { source.set("new"); return null; }).when(documents).handleDocument(any(), any());
        fileService.uploadFile(new MockMultipartFile("file", "new.md", "text/markdown", "# title\nbody".getBytes(StandardCharsets.UTF_8)), 10L);
        fresh();
    }

    @Test void partiallyIndexedUploadInvalidatesEvenWhenProcessingFails() {
        warm(); doAnswer(call -> { source.set("new"); throw new IllegalStateException("partial upload"); })
                .when(documents).handleDocument(any(), any());
        fileService.uploadFile(new MockMultipartFile("file", "new.md", "text/markdown", "# title\nbody".getBytes(StandardCharsets.UTF_8)), 10L);
        fresh();
    }

    @Test void outlineChangeIsVisibleOnlyAfterTheOuterTransactionCommits() {
        warm(); new TransactionTemplate(transactions).executeWithoutResult(status -> {
            outlineService.indexFile(7L, "# title\nbody");
            assertEquals("old", query()); assertEquals(1, reads.get());
        }); fresh();
    }

    @Test void rolledBackOutlineChangeDoesNotAdvanceCacheGeneration() {
        warm(); new TransactionTemplate(transactions).executeWithoutResult(status -> {
            outlineService.indexFile(7L, "# title\nbody"); status.setRollbackOnly();
        }); assertEquals("old", query()); assertEquals(1, reads.get());
    }

    @Test void outlineWriteFailureDoesNotInvalidateRolledBackNavigation() {
        warm(); doThrow(new IllegalStateException("insert failed")).when(outlines).insertNodes(anyList());
        assertThrows(IllegalStateException.class, () -> outlineService.indexFile(7L, "# title\nbody"));
        assertEquals("old", query()); assertEquals(1, reads.get());
    }

    @Test void unchangedOutlineAndAlreadyEmptyOutlineKeepCache() {
        warm(); source.set("new");
        OutlineNodeEntity existing = new OutlineNodeEntity(); existing.setId(100L); existing.setFileId(7L);
        existing.setNodeIndex(0); existing.setLevel(1); existing.setTitle("title"); existing.setHeadingPath("title");
        existing.setSourceStartOffset(0); existing.setSourceEndOffset(7);
        when(outlines.selectNodesByFileId(7L)).thenReturn(List.of(existing));
        outlineService.indexFile(7L, "# title\nbody");
        when(outlines.selectNodesByFileId(7L)).thenReturn(List.of()); outlineService.indexFile(7L, "body");
        assertEquals("old", query()); assertEquals(1, reads.get());
    }

    @Test void removingExistingOutlineInvalidatesAfterCommit() {
        warm(); when(outlines.deleteNodesByFileId(7L)).thenAnswer(call -> { source.set("new"); return 1; });
        outlineService.indexFile(7L, "body"); fresh();
    }

    @Test void repairingOutlineReferencesInvalidatesEvenWhenTitlesMatch() {
        warm(); OutlineNodeEntity node = new OutlineNodeEntity(); node.setId(100L); node.setFileId(7L);
        node.setNodeIndex(0); node.setLevel(1); node.setTitle("title"); node.setHeadingPath("title");
        node.setSourceStartOffset(0); node.setSourceEndOffset(7);
        when(outlines.selectNodesByFileId(7L)).thenReturn(List.of(node));
        ChunkEntity chunk = new ChunkEntity(); chunk.setId(70L); chunk.setChunkIndex(0); chunk.setContent("# title\nbody");
        when(chunks.selectByFileId(7L)).thenReturn(List.of(chunk));
        outlineService.indexFile(7L, "# title\nbody"); fresh();
    }

    /** Serialize through the production RedisConfig; network operations are a concurrent byte store. */
    static class StatefulRedis {
        final Map<String, byte[]> values = new ConcurrentHashMap<>();
        final Set<String> expiring = ConcurrentHashMap.newKeySet();
        final RedisTemplate<String, Object> template = mock(RedisTemplate.class);
        final ValueOperations<String, Object> ops = mock(ValueOperations.class);
        final RedisSerializer<Object> serializer = (RedisSerializer<Object>) new RedisConfig()
                .redisTemplate(mock(RedisConnectionFactory.class)).getValueSerializer();
        volatile boolean failReads, failInitialization, competingInitialization;
        StatefulRedis() {
            when(template.opsForValue()).thenReturn(ops);
            when(ops.get(anyString())).thenAnswer(c -> {
                if (failReads) throw new IllegalStateException("Redis unavailable");
                return serializer.deserialize(values.get(c.getArgument(0)));
            });
            when(ops.setIfAbsent(anyString(), any())).thenAnswer(c -> {
                if (failInitialization) throw new IllegalStateException("Redis SET NX unavailable");
                String key = c.getArgument(0);
                if (competingInitialization) { competingInitialization = false; values.put(key, serializer.serialize("winner")); return false; }
                return values.putIfAbsent(key, serializer.serialize(c.getArgument(1))) == null;
            });
            doAnswer(c -> { values.put(c.getArgument(0), serializer.serialize(c.getArgument(1))); return null; })
                    .when(ops).set(anyString(), any());
            doAnswer(c -> { String key = c.getArgument(0); values.put(key, serializer.serialize(c.getArgument(1))); expiring.add(key); return null; })
                    .when(ops).set(anyString(), any(), anyLong(), any(TimeUnit.class));
            when(template.keys(anyString())).thenAnswer(c -> {
                String prefix = ((String) c.getArgument(0)).replace("*", "");
                return values.keySet().stream().filter(k -> k.startsWith(prefix)).collect(Collectors.toSet());
            });
            when(template.delete(anyCollection())).thenAnswer(c -> {
                Collection<String> keys = c.getArgument(0); long count = 0;
                for (String key : keys) if (values.remove(key) != null) count++; return count;
            });
            when(template.delete(anyString())).thenAnswer(c -> values.remove(c.getArgument(0)) != null);
        }
    }

    /** Real Spring synchronization and REQUIRED participation, with no external resource. */
    static class LocalTransactions extends AbstractPlatformTransactionManager {
        private final ThreadLocal<Tx> current = new ThreadLocal<>();
        static class Tx { boolean active; }
        @Override protected Object doGetTransaction() { Tx tx = current.get(); return tx == null ? new Tx() : tx; }
        @Override protected boolean isExistingTransaction(Object tx) { return ((Tx) tx).active; }
        @Override protected void doBegin(Object tx, TransactionDefinition definition) { ((Tx) tx).active = true; current.set((Tx) tx); }
        @Override protected void doCommit(DefaultTransactionStatus status) {}
        @Override protected void doRollback(DefaultTransactionStatus status) {}
        @Override protected void doCleanupAfterCompletion(Object tx) { current.remove(); }
    }
}
