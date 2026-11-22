package com.yansheng.aiknowledgebase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class FileIndexRetryServiceTest {
    @AfterEach void cleanup() { UserContext.remove(); }
    // Catches absent machine-readable eligibility after an actual ordinary-upload indexing failure.
    @Test void ordinaryFailedUploadOffersRetryFromSavedChunks() {
        var f = new IndexingCompletionStateTest.Fixture(); f.batchFails=true; f.failedText="*";
        FileEntity uploaded=f.upload();
        assertEquals("FAILED",f.rows.get(uploaded.getId()).getStatus());
        assertEquals(2,f.local.get(uploaded.getId()).size());
        var json = new ObjectMapper().findAndRegisterModules().valueToTree(f.uploadsService.getFileById(uploaded.getId()));
        assertTrue(json.path("indexRetryAllowed").asBoolean(), "known ordinary index failure should offer manual retry");
    }

    private IndexingCompletionStateTest.Fixture ready(List<Runnable> queue) {
        var f=new IndexingCompletionStateTest.Fixture(); f.old(7L);
        f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");f.rows.get(7L).setErrorMsg("old failure");
        return f;
    }
    private FileServiceImpl retryService(IndexingCompletionStateTest.Fixture f, java.util.concurrent.Executor executor) {
        var service=new FileServiceImpl(mock(DocumentService.class),f.oss,f.knowledge,f.files,f.chunks,executor,f.retrieval,f.store);
        service.setFileOperations(f.operations.ops);service.setIndexingService(new IndexingServiceImpl(f.embeddings,f.store,f.chunks,20));return service;
    }
    @Test void oneAcceptedRetryReusesExactlyTheOriginalChunksAndClearsFailureOnlyAfterVerification() {
        List<Runnable> queue=new ArrayList<>();var f=ready(queue);var service=retryService(f,queue::add);
        var original=f.local.get(7L); var accepted=assertDoesNotThrow(()->service.retryIndex(7L));
        assertEquals("PROCESSING",accepted.getStatus());assertEquals(1,queue.size());
        assertThrows(BusinessException.class,()->service.retryIndex(7L));assertEquals(1,queue.size());
        when(f.embeddings.embedBatch(anyList())).thenReturn(List.of(new float[]{1f}));
        queue.remove(0).run();assertEquals("SUCCESS",f.rows.get(7L).getStatus());assertNull(f.rows.get(7L).getErrorMsg());assertNull(f.rows.get(7L).getFailureStage());
        assertSame(original,f.local.get(7L));assertEquals(70L,original.get(0).getId());assertEquals("old",original.get(0).getContent());
        verify(f.chunks,never()).insertBatch(anyList());verifyNoInteractions(f.oss);verify(f.retrieval).invalidate(1L);
        clearInvocations(f.embeddings,f.store);assertEquals("SUCCESS",service.retryIndex(7L).getStatus());verifyNoInteractions(f.embeddings,f.store);
    }
    @Test void rejectedExecutorRestoresIndexFailureAndAllowsANewExplicitAttempt() {
        var f=ready(List.of());var service=retryService(f,r->{throw new RejectedExecutionException("full");});
        assertThrows(BusinessException.class,()->service.retryIndex(7L));assertEquals("FAILED",f.rows.get(7L).getStatus());assertEquals("INDEX",f.rows.get(7L).getFailureStage());
        assertTrue(f.local.containsKey(7L));verifyNoInteractions(f.embeddings,f.store);
    }
    @Test void failedVerificationRetainsChunksThenAnotherExplicitRetryCanSucceed() {
        List<Runnable> queue=new ArrayList<>();var f=ready(queue);var service=retryService(f,queue::add);
        when(f.embeddings.embedBatch(anyList())).thenReturn(List.of(new float[]{1f}));f.shortRead=true;
        assertDoesNotThrow(()->service.retryIndex(7L));queue.remove(0).run();assertEquals("FAILED",f.rows.get(7L).getStatus());assertEquals("INDEX",f.rows.get(7L).getFailureStage());
        f.shortRead=false;assertDoesNotThrow(()->service.retryIndex(7L));queue.remove(0).run();assertEquals("SUCCESS",f.rows.get(7L).getStatus());assertEquals(1,f.local.get(7L).size());
    }
    @Test void unknownAndReplacementAndCleanupAndMissingSchemaRefuseWithoutQueueOrProvider() {
        List<Runnable> queue=new ArrayList<>();var f=ready(queue);var service=retryService(f,queue::add);
        for(String stage:Arrays.asList(null,"UNKNOWN","INDEX_REPLACEMENT","CLEANUP")){f.rows.get(7L).setFailureStage(stage);assertThrows(BusinessException.class,()->service.retryIndex(7L));}
        f.rows.get(7L).setFailureStage("INDEX");f.operations.schema=false;
        assertThrows(BusinessException.class,()->service.retryIndex(7L));assertTrue(queue.isEmpty());verifyNoInteractions(f.embeddings,f.store);
        var json=new ObjectMapper().findAndRegisterModules().valueToTree(service.getFileById(7L));assertFalse(json.path("indexRetryAllowed").asBoolean());
        assertEquals("FAILED",f.rows.get(7L).getStatus());
    }
    @Test void emptySavedChunksCannotBeQueuedOrRecoveredAsSuccess() {
        List<Runnable> queue=new ArrayList<>();var f=ready(queue);f.local.clear();var service=retryService(f,queue::add);
        assertThrows(BusinessException.class,()->service.retryIndex(7L));assertTrue(queue.isEmpty());assertEquals("FAILED",f.rows.get(7L).getStatus());
    }

    @Test void staleDeleteReaderCannotBypassARetryThatClaimedInTheMeantime() throws Exception {
        List<Runnable> queue=new java.util.concurrent.CopyOnWriteArrayList<>();var f=ready(queue);var service=retryService(f,queue::add);
        CountDownLatch read=new CountDownLatch(1),release=new CountDownLatch(1);
        doAnswer(c->{FileEntity row=FileOperationClaimTest.copy(f.rows.get(7L));if(Thread.currentThread().getName().equals("stale-delete")){read.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));}return row;}).when(f.files).selectById(7L);
        ExecutorService pool=Executors.newSingleThreadExecutor(r->new Thread(r,"stale-delete"));
        try {
            Future<?> deletion=pool.submit(()->{com.yansheng.aiknowledgebase.entity.UserEntity u=new com.yansheng.aiknowledgebase.entity.UserEntity();u.setId(1L);u.setUsername("owner");UserContext.set(u);try{assertThrows(BusinessException.class,()->service.deleteFile(7L));}finally{UserContext.remove();}});
            assertTrue(read.await(5,TimeUnit.SECONDS));service.retryIndex(7L);release.countDown();deletion.get(5,TimeUnit.SECONDS);
            assertEquals("PROCESSING",f.rows.get(7L).getStatus());assertEquals(1,queue.size());assertTrue(f.local.containsKey(7L));verifyNoInteractions(f.embeddings);verify(f.store,never()).deleteByFileId(anyLong());
        } finally {release.countDown();pool.shutdownNow();}
    }
    @Test void staleKnowledgeAndReplacementTargetsRollBackAllClaimsBeforeAnyVectorCleanup() {
        var f=new IndexingCompletionStateTest.Fixture();f.old(6L);f.old(7L);
        var stale=f.rows.values().stream().map(FileOperationClaimTest::copy).toList();f.rows.get(7L).setStatus("PROCESSING");
        doReturn(stale).when(f.files).selectFileByKnowledgeId(10L);
        assertThrows(BusinessException.class,()->f.notes.deleteKnowledge(10L));assertEquals("SUCCESS",f.rows.get(6L).getStatus());
        FileEntity fresh=f.upload();assertEquals("FAILED",f.rows.get(fresh.getId()).getStatus());assertEquals("CLEANUP",f.rows.get(fresh.getId()).getFailureStage());
        assertEquals("SUCCESS",f.rows.get(6L).getStatus());assertTrue(f.local.keySet().containsAll(List.of(6L,7L)));verify(f.store,never()).deleteByFileId(anyLong());
    }
    @Test void replacementIndexFailureCannotBeRetriedAsAnOrdinaryNewFile() {
        var f=new IndexingCompletionStateTest.Fixture();f.old(7L);f.batchFails=true;f.failedText="*";FileEntity failed=f.upload();
        assertEquals("INDEX_REPLACEMENT",f.rows.get(failed.getId()).getFailureStage());clearInvocations(f.embeddings,f.store);
        assertThrows(BusinessException.class,()->f.uploadsService.retryIndex(failed.getId()));verifyNoInteractions(f.embeddings,f.store);assertTrue(f.rows.containsKey(7L));
    }
    @Test void missingStageColumnKeepsOriginalUploadAndListsUsableWithoutOfferingRetry() {
        var f=new IndexingCompletionStateTest.Fixture();f.operations.schema=false;f.batchFails=true;f.failedText="*";FileEntity failed=f.upload();
        assertEquals("FAILED",f.rows.get(failed.getId()).getStatus());assertNull(f.rows.get(failed.getId()).getFailureStage());
        assertEquals(1,f.uploadsService.listByKnowledgeId(10L).size());
        var json=new ObjectMapper().findAndRegisterModules().valueToTree(f.uploadsService.getFileById(failed.getId()));assertFalse(json.path("indexRetryAllowed").asBoolean());
    }

    @Test void retryCannotRebuildAChunkSnapshotRemovedByFailedRealDeletionBeforeItsClaim() throws Exception {
        var f=ready(List.of());var service=retryService(f,Runnable::run);
        when(f.embeddings.embedBatch(anyList())).thenReturn(List.of(new float[]{1f}));
        CountDownLatch beforeClaim=new CountDownLatch(1),resume=new CountDownLatch(1);
        FileOperationClaims claims=spy(f.operations.ops);
        doAnswer(c->{beforeClaim.countDown();assertTrue(resume.await(5,TimeUnit.SECONDS));return c.callRealMethod();})
                .when(claims).claimRetry(7L,10L);
        service.setFileOperations(claims);
        doThrow(new IllegalStateException("controlled file-row delete failure")).when(f.files).deleteById(7L);
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try {
            Future<?> retry=pool.submit(()->{
                com.yansheng.aiknowledgebase.entity.UserEntity u=new com.yansheng.aiknowledgebase.entity.UserEntity();u.setId(1L);u.setUsername("owner");UserContext.set(u);
                try {try{service.retryIndex(7L);}catch(BusinessException rejected){/* Source disappeared; retry must refuse. */}}
                finally{UserContext.remove();}
            });
            assertTrue(beforeClaim.await(5,TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class,()->service.deleteFile(7L));
            assertFalse(f.local.containsKey(7L));assertEquals("FAILED",f.rows.get(7L).getStatus());assertEquals("INDEX",f.rows.get(7L).getFailureStage());
            clearInvocations(f.embeddings,f.store);resume.countDown();retry.get(5,TimeUnit.SECONDS);
            assertEquals("FAILED",f.rows.get(7L).getStatus());assertEquals("INDEX",f.rows.get(7L).getFailureStage());
            assertNotNull(f.rows.get(7L).getErrorMsg());assertFalse(f.local.containsKey(7L));assertEquals(0,f.vectorCount(7L));
            verifyNoInteractions(f.embeddings,f.store);
        } finally {resume.countDown();pool.shutdownNow();}
    }
    @Test void chunkReadFailureAfterClaimRestoresIndexFailureWithoutQueueOrProvider() {
        List<Runnable> queue=new ArrayList<>();var f=ready(queue);var service=retryService(f,queue::add);
        doAnswer(c->{if("PROCESSING".equals(f.rows.get(7L).getStatus()))throw new IllegalStateException("controlled chunk read failure");return f.local.get(7L);})
                .when(f.chunks).selectByFileId(7L);
        assertThrows(BusinessException.class,()->service.retryIndex(7L));
        assertEquals("FAILED",f.rows.get(7L).getStatus());assertEquals("INDEX",f.rows.get(7L).getFailureStage());assertNotNull(f.rows.get(7L).getErrorMsg());
        assertEquals(1,f.local.get(7L).size());assertTrue(queue.isEmpty());verifyNoInteractions(f.embeddings,f.store);verify(f.retrieval).invalidate(1L);
    }
}
