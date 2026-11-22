package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.service.parser.*;
import com.yansheng.aiknowledgebase.service.splitter.DocumentSplitter;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Offline real write chain; only storage, embedding, parser and optional outline boundaries are doubles. */
class IndexingCompletionStateTest {
    private Fixture f;
    @BeforeEach void setup() { f = new Fixture(); }
    @AfterEach void cleanup() { UserContext.remove(); }

    // Catches swallowed per-chunk failure becoming a successful upload, and premature old-version deletion.
    @Test void partialIndexFailureMarksUploadFailedAndPreservesOldSources() {
        f.old(7L); f.batchFails = true; f.failedText = "second";
        FileEntity uploaded = f.upload();
        assertEquals("PROCESSING", uploaded.getStatus());
        assertEquals("FAILED", f.rows.get(uploaded.getId()).getStatus());
        assertNotNull(f.rows.get(uploaded.getId()).getErrorMsg());
        assertTrue(f.rows.containsKey(7L)); assertTrue(f.local.containsKey(7L));
        assertTrue(f.vectors.containsKey(70L));
        assertEquals(2, f.local.get(uploaded.getId()).size());
        assertEquals(1, f.vectorCount(uploaded.getId()));
    }
    // Catches the note's initial SUCCESS and absence of FAILED persistence, through real indexing.
    @Test void failedNoteRetainsChunksAndPublishesFailureBeforeRethrowing() {
        f.batchFails = true; f.failedText = "second";
        assertThrows(RuntimeException.class, () -> f.notes.createNote(10L, "note", "body", null));
        FileEntity note = f.rows.get(8L);
        assertEquals("PROCESSING", f.initialStatus);
        assertEquals("FAILED", note.getStatus()); assertNotNull(note.getErrorMsg());
        assertEquals(2, f.local.get(8L).size()); assertEquals(1, f.vectorCount(8L));
    }
    @Test void successfulFallbackNoteCompletesOnlyAfterEveryVectorIsConfirmed() {
        f.batchFails = true;
        f.notes.createNote(10L, "note", "body", null);
        assertEquals("PROCESSING", f.initialStatus);
        assertEquals("SUCCESS", f.rows.get(8L).getStatus());
        assertEquals(2, f.vectorCount(8L)); assertEquals(2, f.local.get(8L).size());
    }
    @Test void missingChunkIdCannotCompleteNoteEvenWhenRemainingVectorsExist() {
        f.missingId = true;
        assertThrows(RuntimeException.class, () -> f.notes.createNote(10L, "note", "body", null));
        assertEquals("FAILED", f.rows.get(8L).getStatus());
        assertEquals(2, f.local.get(8L).size());
    }
    @Test void incompleteReadbackCannotCompleteUploadOrRemoveOldVersion() {
        f.old(7L); f.shortRead = true;
        FileEntity uploaded = f.upload();
        assertEquals("PROCESSING", uploaded.getStatus());
        assertEquals("FAILED", f.rows.get(uploaded.getId()).getStatus());
        assertTrue(f.rows.containsKey(7L)); assertEquals(2, f.vectorCount(8L));
    }
    @Test void unavailableReadbackCannotCompleteNote() {
        f.readFails = true;
        assertThrows(RuntimeException.class, () -> f.notes.createNote(10L, "note", "body", null));
        assertEquals("FAILED", f.rows.get(8L).getStatus()); assertEquals(2, f.vectorCount(8L));
    }
    @Test void allFailedChunksCannotCompleteNote() {
        f.batchFails = true; f.failedText = "*";
        assertThrows(RuntimeException.class, () -> f.notes.createNote(10L, "note", "body", null));
        assertEquals("FAILED", f.rows.get(8L).getStatus()); assertEquals(0, f.vectorCount(8L));
    }
    @Test void completedNewIndexButLaterOldCleanupFailurePreservesEveryOldLocalSource() {
        f.old(6L); f.old(7L); f.cleanupFails = 7L;
        FileEntity uploaded = f.upload();
        assertEquals("PROCESSING", uploaded.getStatus());
        assertEquals("FAILED", f.rows.get(uploaded.getId()).getStatus()); assertNotNull(f.rows.get(uploaded.getId()).getErrorMsg());
        assertTrue(f.rows.keySet().containsAll(List.of(6L, 7L, 8L)));
        assertTrue(f.local.keySet().containsAll(List.of(6L, 7L, 8L)));
        assertEquals(0, f.vectorCount(6L)); assertEquals(1, f.vectorCount(7L));
    }
    @Test void sameNameProcessingVersionRejectsBeforeAnyUploadOrNewSource() {
        f.old(7L); f.rows.get(7L).setStatus("PROCESSING");
        assertThrows(RuntimeException.class, f::upload);
        assertEquals(Set.of(7L), f.rows.keySet()); assertEquals(0, f.uploads);
        assertEquals(1, f.vectorCount(7L));
    }
    @Test void optionalOutlineFailureDoesNotPreventVerifiedNoteSuccess() {
        when(f.outlines.indexFile(anyLong(), anyString())).thenThrow(new IllegalStateException("outline offline"));
        f.notes.createNote(10L, "note", "body", null);
        assertEquals("SUCCESS", f.rows.get(8L).getStatus()); assertEquals(2, f.vectorCount(8L));
    }

    static class Fixture {
        final Map<Long, FileEntity> rows = new LinkedHashMap<>();
        final Map<Long, List<ChunkEntity>> local = new LinkedHashMap<>();
        final Map<Long, Long> vectors = new HashMap<>();
        final FileMapper files = mock(FileMapper.class);
        final ChunkMapper chunks = mock(ChunkMapper.class);
        final KnowledgeMapper knowledge = mock(KnowledgeMapper.class);
        final VectorStoreService store = mock(VectorStoreService.class);
        final EmbeddingService embeddings = mock(EmbeddingService.class);
        final OutlineIndexService outlines = mock(OutlineIndexService.class);
        final OssService oss = mock(OssService.class);
        final RetrievalService retrieval = mock(RetrievalService.class);
        final FileServiceImpl uploadsService;
        final KnowledgeServiceImpl notes;
        final FileOperationClaimTest.Store operations;
        boolean batchFails, shortRead, readFails, missingId;
        String failedText, initialStatus;
        Long cleanupFails;
        int uploads;
        Fixture() {
            UserEntity user = new UserEntity(); user.setId(1L); user.setUsername("owner"); UserContext.set(user);
            KnowledgeEntity k = new KnowledgeEntity(); k.setId(10L); k.setUserId(1L); k.setAuthor("owner");
            when(knowledge.selectById(10L)).thenReturn(k);
            when(files.selectFileByKnowledgeId(10L)).thenAnswer(c -> new ArrayList<>(rows.values()));
            when(files.selectById(anyLong())).thenAnswer(c -> rows.get(c.getArgument(0)));
            doAnswer(c -> { FileEntity row = c.getArgument(0); row.setId(8L); initialStatus = row.getStatus(); FileEntity stored = new FileEntity(); org.springframework.beans.BeanUtils.copyProperties(row, stored); rows.put(8L, stored); return null; })
                    .when(files).saveFile(any());
            doAnswer(c -> { FileEntity row = rows.get(c.getArgument(0)); row.setStatus(c.getArgument(1)); row.setErrorMsg(c.getArgument(2)); return 1; })
                    .when(files).updateStatus(anyLong(), anyString(), nullable(String.class));
            doAnswer(c -> { return rows.remove(c.getArgument(0)) == null ? 0 : 1; }).when(files).deleteById(anyLong());
            when(chunks.insertBatch(anyList())).thenAnswer(c -> {
                List<ChunkEntity> list = c.getArgument(0);
                for (int i=0; i<list.size(); i++) if (!missingId || i != 1) list.get(i).setId(80L+i);
                local.put(list.get(0).getFileId(), list); return list.size();
            });
            when(chunks.deleteByFileId(anyLong())).thenAnswer(c -> local.remove(c.getArgument(0)) == null ? 0 : 1);
            when(embeddings.embedBatch(anyList())).thenAnswer(c -> {
                if (batchFails) throw new IllegalStateException("batch unavailable");
                return List.of(new float[]{1f}, new float[]{2f});
            });
            when(embeddings.embed(anyString())).thenAnswer(c -> {
                if ("*".equals(failedText) || Objects.equals(failedText, c.getArgument(0))) throw new IllegalStateException("embedding rejected");
                return new float[]{1f};
            });
            doAnswer(c -> { List<ChunkEntity> list = c.getArgument(1); for (ChunkEntity chunk : list) vectors.put(chunk.getId(), c.getArgument(0)); return null; })
                    .when(store).insertBatch(anyLong(), anyList(), anyList());
            doAnswer(c -> { vectors.put(c.getArgument(0), c.getArgument(1)); return null; })
                    .when(store).insert(anyLong(), anyLong(), anyString(), any());
            when(store.countExisting(anyList())).thenAnswer(c -> {
                if (readFails) throw new IllegalStateException("readback unavailable");
                List<Long> ids = c.getArgument(0); int count = (int) ids.stream().filter(vectors::containsKey).count();
                return shortRead ? count-1 : count;
            });
            doAnswer(c -> { Long id = c.getArgument(0); if (id.equals(cleanupFails)) throw new IllegalStateException("cleanup incomplete"); vectors.values().removeIf(id::equals); return null; })
                    .when(store).deleteByFileId(anyLong());
            when(oss.upload(any())).thenAnswer(c -> { uploads++; return "memory://new"; });
            ParserFactory parsers = mock(ParserFactory.class); DocumentParser parser = mock(DocumentParser.class);
            when(parsers.getParser(any())).thenReturn(parser); when(parser.parse(any())).thenReturn("body");
            DocumentSplitter splitter = mock(DocumentSplitter.class); when(splitter.split(anyString())).thenReturn(List.of("first", "second"));
            DocumentService document = new DocumentServiceImpl(parsers, splitter, new ChunkServiceImpl(chunks),
                    new IndexingServiceImpl(embeddings, store, chunks, 20), outlines);
            uploadsService = new FileServiceImpl(document, oss, knowledge, files, chunks, Runnable::run, retrieval, store);
            notes = new KnowledgeServiceImpl(knowledge, files, chunks, store, document, mock(RedisTemplate.class));
            notes.setRetrievalService(retrieval);
            operations = new FileOperationClaimTest.Store(files, rows);
            uploadsService.setFileOperations(operations.ops);
            uploadsService.setIndexingService(new IndexingServiceImpl(embeddings, store, chunks, 20));
            notes.setFileOperations(operations.ops);
            when(chunks.selectByFileId(anyLong())).thenAnswer(c -> local.getOrDefault(c.getArgument(0), List.of()));
        }
        int vectorCount(Long id) { return (int) vectors.values().stream().filter(id::equals).count(); }
        void old(Long id) {
            FileEntity row = new FileEntity(); row.setId(id); row.setUserId(1L); row.setKnowledgeId(10L);
            row.setFileName("report.md"); row.setStatus("SUCCESS"); row.setFileUrl("memory://old"+id); rows.put(id, row);
            ChunkEntity chunk = new ChunkEntity(); chunk.setId(id*10); chunk.setFileId(id); chunk.setContent("old");
            local.put(id, List.of(chunk)); vectors.put(id*10, id);
        }
        FileEntity upload() { return uploadsService.uploadFile(new MockMultipartFile("file", "report.md", "text/markdown", "body".getBytes(StandardCharsets.UTF_8)), 10L); }
    }
}
