package com.yansheng.aiknowledgebase;

import com.aliyun.dashvector.DashVectorCollection;
import com.aliyun.dashvector.models.*;
import com.aliyun.dashvector.models.requests.*;
import com.aliyun.dashvector.models.responses.Response;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.service.FileOperationClaims;
import com.yansheng.aiknowledgebase.service.parser.ParserFactory;
import com.yansheng.aiknowledgebase.service.splitter.SimpleTextSplitter;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Offline real SDK deletion and service entry points, backed by controlled local and vector stores. */
class ExternalCleanupRetryTest {
    private IndexingCompletionStateTest.Fixture f;
    private Sdk sdk;
    private FileServiceImpl files;
    private KnowledgeServiceImpl knowledge;
    @BeforeEach void setup() {
        f = new IndexingCompletionStateTest.Fixture(); sdk = new Sdk();
        files = new FileServiceImpl(mock(com.yansheng.aiknowledgebase.service.DocumentService.class), f.oss,
                f.knowledge, f.files, f.chunks, Runnable::run, f.retrieval, sdk.store);
        var documents = new DocumentServiceImpl(mock(ParserFactory.class), new SimpleTextSplitter(500, 100),
                new ChunkServiceImpl(f.chunks), new IndexingServiceImpl(f.embeddings, sdk.store, f.chunks, 20), f.outlines);
        knowledge = new KnowledgeServiceImpl(f.knowledge, f.files, f.chunks, sdk.store,
                documents, mock(RedisTemplate.class));
        knowledge.setRetrievalService(f.retrieval);
        files.setFileOperations(f.operations.ops); knowledge.setFileOperations(f.operations.ops);
        doAnswer(c -> {
            List<Long> ids = f.rows.values().stream().filter(row -> row.getKnowledgeId().equals(c.getArgument(0)))
                    .map(FileEntity::getId).toList();
            for (Long id : ids) { f.rows.remove(id); f.local.remove(id); } // File FK cascades to its chunks.
            return ids.size();
        }).when(f.files).deleteByKnowledgeId(10L);
        var parent = f.knowledge.selectById(10L);
        doAnswer(c -> sdk.knowledgeExists ? parent : null).when(f.knowledge).selectById(10L);
        when(f.knowledge.delete(10L)).thenAnswer(c -> { sdk.knowledgeExists = false; return 1; });
    }
    @AfterEach void cleanup() { UserContext.remove(); }
    private void old(Long id) { f.old(id); sdk.docs.put(String.valueOf(id*10), id); }

    private void saveIndexedNote() {
        String body = "newly saved note in deleted knowledge";
        doReturn(List.of(new float[]{1f, 0f})).when(f.embeddings).embedBatch(List.of(body));
        knowledge.createNote(10L, "manual note", body, null);
        assertEquals("SUCCESS", f.files.selectById(8L).getStatus());
        assertEquals(body, f.chunks.selectByFileId(8L).get(0).getContent());
        assertEquals(8L, sdk.docs.get("80"));
        assertEquals(body, sdk.contents.get("80"));
    }

    private void assertIndexedNoteFullyDeleted() {
        assertNull(f.knowledge.selectById(10L));
        assertNull(f.files.selectById(8L));
        assertTrue(f.chunks.selectByFileId(8L).isEmpty());
        assertEquals(Map.of(), sdk.docs, "indexed document bodies remaining after deletion: " + sdk.contents);
    }

    @Test void enumeratedIndexedNoteIsCleanedWhenKnowledgeIsDeleted() {
        saveIndexedNote();
        knowledge.deleteKnowledge(10L);
        assertIndexedNoteFullyDeleted();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void indexedNoteSavedAfterFileSnapshotSurvivesTheConflictAndIsRemovedOnRetry(boolean hasOriginal) {
        if (hasOriginal) old(7L);
        AtomicBoolean saved = new AtomicBoolean();
        doAnswer(call -> {
            List<FileEntity> snapshot = List.copyOf(f.rows.values());
            if (saved.compareAndSet(false, true)) {
                assertEquals(hasOriginal ? 1 : 0, snapshot.size());
                saveIndexedNote();
            }
            return snapshot;
        }).when(f.files).selectFileByKnowledgeId(10L);
        BusinessException conflict = assertThrows(BusinessException.class, () -> knowledge.deleteKnowledge(10L));
        assertTrue(conflict.getMessage().contains("重试"));
        assertTrue(saved.get());
        assertNotNull(f.knowledge.selectById(10L));
        assertEquals("SUCCESS", f.files.selectById(8L).getStatus());
        assertEquals("newly saved note in deleted knowledge", f.chunks.selectByFileId(8L).get(0).getContent());
        assertEquals(8L, sdk.docs.get("80"));
        assertEquals("newly saved note in deleted knowledge", sdk.contents.get("80"));
        verify(f.knowledge, never()).delete(anyLong());
        verify(f.files, never()).deleteByKnowledgeId(anyLong());
        if (hasOriginal) {
            assertEquals("SUCCESS", f.files.selectById(7L).getStatus());
            assertFalse(f.chunks.selectByFileId(7L).isEmpty());
            assertFalse(sdk.docs.containsKey("70"), "completed remote cleanup cannot be rolled back");
        }
        knowledge.deleteKnowledge(10L);
        assertIndexedNoteFullyDeleted();
    }
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void competingFileDeleteOrCleanupAfterEnumerationPreservesOtherFilesForExplicitRetry(boolean fileDeleted) {
        old(6L);
        old(7L);
        AtomicBoolean firstEnumeration = new AtomicBoolean(true);
        AtomicReference<FileOperationClaims.Claim> competingClaim = new AtomicReference<>();
        doAnswer(call -> {
            List<FileEntity> snapshot = f.rows.values().stream().map(FileOperationClaimTest::copy).toList();
            if (firstEnumeration.getAndSet(false)) {
                if (fileDeleted) files.deleteFile(7L);
                else competingClaim.set(f.operations.ops.claimCleanup(List.of(7L), 10L));
                saveIndexedNote();
            }
            return snapshot;
        }).when(f.files).selectFileByKnowledgeId(10L);

        BusinessException conflict = assertThrows(BusinessException.class, () -> knowledge.deleteKnowledge(10L));
        String visible = new GlobalExceptionHandler().handleBusinessException(conflict).getMessage();
        assertNotNull(f.knowledge.selectById(10L));
        verify(f.knowledge, never()).delete(10L);
        assertEquals("SUCCESS", f.files.selectById(6L).getStatus());
        assertEquals("old", f.chunks.selectByFileId(6L).get(0).getContent());
        assertEquals(6L, sdk.docs.get("60"));
        assertEquals("SUCCESS", f.files.selectById(8L).getStatus());
        String body = "newly saved note in deleted knowledge";
        assertEquals(body, f.chunks.selectByFileId(8L).get(0).getContent());
        assertEquals(body, sdk.contents.get("80"));
        if (fileDeleted) {
            assertNull(f.files.selectById(7L));
            assertTrue(f.chunks.selectByFileId(7L).isEmpty());
            assertFalse(sdk.docs.containsKey("70"));
        } else {
            FileEntity occupied = f.files.selectById(7L);
            assertEquals("PROCESSING", occupied.getStatus());
            assertEquals("CLEANUP", occupied.getFailureStage());
            assertEquals(7L, sdk.docs.get("70"));
            f.operations.ops.restore(competingClaim.get());
        }

        knowledge.deleteKnowledge(10L);
        assertIndexedNoteFullyDeleted();
        assertTrue(f.rows.isEmpty());
        assertTrue(f.local.isEmpty());
        assertTrue(visible.contains("重试"), "初始枚举的文件已被删除或占用，实际对外响应为 " + visible);
    }

    @Test void localFinalizationFailureRollsBackFileAndChunkRemovalBeforeRestore() {
        old(7L);
        f.operations.enlist = () -> {
            var local = new HashMap<>(f.local);
            boolean existed = sdk.knowledgeExists;
            return () -> { f.local.clear(); f.local.putAll(local); sdk.knowledgeExists = existed; };
        };
        doAnswer(c -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "DB finalization must be atomic");
            assertNull(f.files.selectById(7L));
            assertTrue(f.chunks.selectByFileId(7L).isEmpty());
            sdk.knowledgeExists = false;
            throw new IllegalStateException("synthetic parent write failure");
        }).when(f.knowledge).delete(10L);
        assertThrows(IllegalStateException.class, () -> knowledge.deleteKnowledge(10L));
        assertTrue(sdk.knowledgeExists);
        assertEquals("SUCCESS", f.files.selectById(7L).getStatus());
        assertFalse(f.chunks.selectByFileId(7L).isEmpty());
        assertTrue(sdk.docs.isEmpty());
        doAnswer(c -> { sdk.knowledgeExists = false; return 1; }).when(f.knowledge).delete(10L);
        knowledge.deleteKnowledge(10L);
        assertFalse(sdk.knowledgeExists); assertTrue(f.rows.isEmpty()); assertTrue(f.local.isEmpty());
    }

    // Catches loss of original file/chunk identity before external cleanup, including process recreation.
    @Test void failedFileCleanupRetainsSameIdAndChunksForRetryAfterServiceRecreation() {
        old(7L); sdk.blockedFile = 7L;
        BusinessException error = assertThrows(BusinessException.class, () -> files.deleteFile(7L));
        String visible = new GlobalExceptionHandler().handleBusinessException(error).getMessage();
        assertTrue(visible.contains("本地资料保留")); assertTrue(visible.contains("重试"));
        assertFalse(visible.contains("blocked"));
        assertTrue(f.rows.containsKey(7L)); assertEquals(1, f.local.get(7L).size()); assertEquals(7L, sdk.docs.get("70"));
        sdk.blockedFile = null;
        FileServiceImpl restarted = new FileServiceImpl(mock(com.yansheng.aiknowledgebase.service.DocumentService.class), f.oss,
                f.knowledge, f.files, f.chunks, Runnable::run, f.retrieval, sdk.store);
        restarted.setFileOperations(f.operations.ops);
        restarted.deleteFile(7L);
        assertTrue(f.rows.isEmpty()); assertTrue(f.local.isEmpty()); assertTrue(sdk.docs.isEmpty());
    }
    @Test void laterFileCleanupFailurePreservesAllKnowledgeLocalSourcesUntilSameIdRetry() {
        old(6L); old(7L); sdk.blockedFile = 7L;
        BusinessException error = assertThrows(BusinessException.class, () -> knowledge.deleteKnowledge(10L));
        String visible = new GlobalExceptionHandler().handleBusinessException(error).getMessage();
        assertTrue(visible.contains("本地资料保留")); assertTrue(visible.contains("重试"));
        assertEquals(Set.of(6L,7L), f.rows.keySet()); assertEquals(Set.of(6L,7L), f.local.keySet());
        assertTrue(sdk.knowledgeExists); assertFalse(sdk.docs.containsKey("60")); assertTrue(sdk.docs.containsKey("70"));
        sdk.blockedFile = null; knowledge.deleteKnowledge(10L);
        assertTrue(f.rows.isEmpty()); assertTrue(f.local.isEmpty()); assertFalse(sdk.knowledgeExists); assertTrue(sdk.docs.isEmpty());
    }
    @Test void processingKnowledgeRejectsBeforeAnyExternalOrLocalWrite() {
        old(6L); old(7L); f.rows.get(7L).setStatus("PROCESSING");
        assertThrows(RuntimeException.class, () -> knowledge.deleteKnowledge(10L));
        assertEquals(Set.of("60","70"), sdk.docs.keySet()); assertEquals(Set.of(6L,7L), f.rows.keySet());
        assertEquals(Set.of(6L,7L), f.local.keySet()); assertEquals(0, sdk.deletes);
    }
    @Test void expiredOssFailureDoesNotPreventVectorAndLocalCleanup() {
        old(7L); doThrow(new IllegalStateException("expired OSS")).when(f.oss).delete(any());
        assertDoesNotThrow(() -> files.deleteFile(7L));
        assertTrue(sdk.docs.isEmpty()); assertTrue(f.rows.isEmpty()); assertTrue(f.local.isEmpty());
    }
    @Test void lastPageNeedsASecondQueryAndMustNotDeleteAnotherFile() {
        sdk.docs.put("70",7L); sdk.docs.put("90",9L);
        sdk.store.deleteByFileId(7L);
        assertEquals(Map.of("90",9L), sdk.docs); assertEquals(2, sdk.queries);
    }
    @Test void unavailableCollectionFailsInsteadOfPretendingCleanupSucceeded() {
        assertThrows(RuntimeException.class, () -> new VectorStoreServiceImpl().deleteByFileId(7L));
        assertDoesNotThrow(() -> new VectorStoreServiceImpl().deleteByFileId(null));
    }
    @Test void malformedOrFailedQueriesCannotConfirmEmpty() {
        for (String mode : List.of("nullResponse","nullOutput","nullDoc","queryError","queryThrows")) {
            Sdk broken = new Sdk(); broken.mode = mode;
            assertThrows(RuntimeException.class, () -> broken.store.deleteByFileId(7L), mode);
        }
    }
    @Test void malformedOrFailedDeleteCannotLoseOriginalLocalIdentity() {
        old(7L);
        for (String mode : List.of("nullDelete","deleteError","deleteThrows")) {
            sdk.mode = mode;
            assertThrows(RuntimeException.class, () -> files.deleteFile(7L), mode);
            assertTrue(f.rows.containsKey(7L)); assertTrue(f.local.containsKey(7L)); assertTrue(sdk.docs.containsKey("70"));
        }
    }
    @Test void emptyDeleteOutputCannotBeTreatedAsEmptyVectorStorage() {
        sdk.docs.put("70",7L); sdk.mode = "emptyDelete";
        assertThrows(RuntimeException.class, () -> sdk.store.deleteByFileId(7L)); assertTrue(sdk.docs.containsKey("70"));
        assertTrue(sdk.deletes <= 50);
    }
    @Test void exactlyFiftyPagesCanSucceedAfterFinalEmptyQueryWithoutExtraDeletion() {
        for (int i=0;i<5000;i++) sdk.docs.put(String.valueOf(i),7L);
        sdk.store.deleteByFileId(7L);
        assertTrue(sdk.docs.isEmpty()); assertEquals(50,sdk.deletes); assertEquals(51,sdk.queries);
    }
    @Test void residualAfterSafetyLimitFailsWithoutFiftyFirstDelete() {
        for (int i=0;i<5001;i++) sdk.docs.put(String.valueOf(i),7L);
        assertThrows(RuntimeException.class, () -> sdk.store.deleteByFileId(7L));
        assertEquals(1,sdk.docs.size()); assertEquals(50,sdk.deletes); assertEquals(51,sdk.queries);
    }

    static class Sdk {
        final Map<String,Long> docs = new LinkedHashMap<>();
        final Map<String,String> contents = new LinkedHashMap<>();
        final DashVectorCollection collection = mock(DashVectorCollection.class);
        final VectorStoreServiceImpl store = new VectorStoreServiceImpl();
        Long blockedFile; String mode = "ok"; int queries, deletes; boolean knowledgeExists = true;
        Sdk() {
            CollectionMeta meta = mock(CollectionMeta.class); when(meta.getDimension()).thenReturn(2);
            when(collection.getCollectionMeta()).thenReturn(meta); ReflectionTestUtils.setField(store,"collection",collection);
            when(collection.upsert(any(UpsertDocRequest.class))).thenAnswer(c -> {
                UpsertDocRequest request = c.getArgument(0);
                List<DocOpResult> result = new ArrayList<>();
                for (Doc doc : request.getDocs()) {
                    docs.put(doc.getId(), ((Number)doc.getFields().get("file_id")).longValue());
                    contents.put(doc.getId(), (String)doc.getFields().get("content"));
                    result.add(DocOpResult.builder().id(doc.getId()).code(0).build());
                }
                return Response.create(0, "OK", "u", result);
            });
            when(collection.fetch(any(FetchDocRequest.class))).thenAnswer(c -> {
                FetchDocRequest request = c.getArgument(0);
                Map<String,Doc> found = new LinkedHashMap<>();
                for (String id : request.getIds()) {
                    if (docs.containsKey(id)) found.put(id, Doc.builder().id(id)
                            .field("file_id", docs.get(id)).field("content", contents.get(id)).build());
                }
                return Response.create(0, "OK", "f", found);
            });
            when(collection.query(any(QueryDocRequest.class))).thenAnswer(c -> {
                queries++; QueryDocRequest request = c.getArgument(0);
                assertTrue(request.getFilter().matches("file_id = [0-9]+"));
                Long id = Long.valueOf(request.getFilter().substring(10));
                if (mode.equals("nullResponse")) return null;
                if (mode.equals("nullOutput")) return Response.create(0,"OK","q",null);
                if (mode.equals("queryError")) return Response.create(-1,"offline","q",List.of());
                if (mode.equals("queryThrows")) throw new IllegalStateException("SDK query offline");
                if (mode.equals("nullDoc")) return Response.create(0,"OK","q",Arrays.asList((Doc)null));
                List<Doc> found = docs.entrySet().stream().filter(e -> e.getValue().equals(id)).limit(request.getTopk())
                        .map(e -> Doc.builder().id(e.getKey()).build()).toList();
                return Response.create(0,"OK","q",found);
            });
            when(collection.delete(any(DeleteDocRequest.class))).thenAnswer(c -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "no DB lock over vector deletion");
                deletes++; DeleteDocRequest request = c.getArgument(0);
                if (mode.equals("nullDelete")) return null;
                if (mode.equals("deleteError")) return Response.create(-1,"offline","d",List.of());
                if (mode.equals("deleteThrows")) throw new IllegalStateException("SDK delete offline");
                if (mode.equals("emptyDelete")) return Response.create(0,"OK","d",List.of());
                List<DocOpResult> result = new ArrayList<>();
                for (String id:request.getIds()) {
                    boolean failed = Objects.equals(blockedFile,docs.get(id));
                    if (!failed) { docs.remove(id); contents.remove(id); }
                    result.add(DocOpResult.builder().id(id).code(failed?-1:0).message(failed?"blocked":"OK").build());
                }
                return Response.create(0,"OK","d",result);
            });
        }
    }
}
