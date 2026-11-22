package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.redis.core.RedisTemplate;
import java.util.*;
import java.util.concurrent.CancellationException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real services, stateful local rows, mocked provider/Redis boundaries; never Boot or SDK transport. */
class FileIndexRecoveryTest {
 @AfterEach void clear(){UserContext.remove();}
 @Test void enabledQueuedRetryReadsCurrentSavedChunksWhenWorkerActuallyStarts() {
  var f=new IndexingCompletionStateTest.Fixture();f.old(7L);f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");List<Runnable> queue=new ArrayList<>();
  var service=new FileServiceImpl(mock(DocumentService.class),f.oss,f.knowledge,f.files,f.chunks,queue::add,f.retrieval,f.store);service.setFileOperations(f.operations.ops);service.setIndexingService(new IndexingServiceImpl(f.embeddings,f.store,f.chunks,20));
  try(var context=new AnnotationConfigApplicationContext()) {
   var props=context.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));
   context.registerBean(FileOperationClaims.class,()->f.operations.ops);context.refresh();service.retryIndex(7L);assertEquals(1,queue.size());
   ChunkEntity current=new ChunkEntity();current.setId(71L);current.setFileId(7L);current.setContent("current saved body");f.local.put(7L,List.of(current));clearInvocations(f.embeddings,f.store);queue.remove(0).run();
   assertEquals("SUCCESS",f.rows.get(7L).getStatus());verify(f.embeddings).embedBatch(List.of("current saved body"));assertFalse(f.vectors.containsKey(70L)&&!f.vectors.containsKey(71L));verifyNoInteractions(f.oss);
  }
 }
 @Test void cancellationFromBatchEmbeddingNeverFallsBackOrPublishesVectors() {
  EmbeddingService embedding=mock(EmbeddingService.class);VectorStoreService vectors=mock(VectorStoreService.class);ChunkMapper chunks=mock(ChunkMapper.class);ChunkEntity row=new ChunkEntity();row.setId(70L);row.setFileId(7L);row.setContent("body");
  when(embedding.embedBatch(anyList())).thenThrow(new CancellationException("lost token"));when(embedding.embed(anyString())).thenReturn(new float[]{1});when(vectors.countExisting(anyList())).thenReturn(1);
  assertThrows(CancellationException.class,()->new IndexingServiceImpl(embedding,vectors,chunks,20).indexChunks(7L,List.of(row)));verify(embedding,never()).embed(anyString());verifyNoInteractions(vectors);
 }
 @Test void authenticatedVectorCandidatesUseOnlyCurrentDatabaseBodiesAndRejectWrongFiles() {
  EmbeddingService embedding=mock(EmbeddingService.class);VectorStoreService vectors=mock(VectorStoreService.class);FileMapper files=mock(FileMapper.class);ChunkMapper chunks=mock(ChunkMapper.class);RedisTemplate<String,Object> redis=mock(RedisTemplate.class);
  when(files.selectFileIdsByUserId(1L)).thenReturn(List.of(7L));when(embedding.embed(anyString())).thenReturn(new float[]{1});
  when(vectors.search(any(),eq(5),anyString())).thenReturn(List.of(new SearchResult(7L,70L,"provider private body",.2),new SearchResult(7L,71L,"wrong file body",.3),new SearchResult(7L,72L,"deleted chunk body",.4)));
  SearchResult db=new SearchResult(7L,70L,"trusted saved body",null);db.setChunkIndex(4);SearchResult wrong=new SearchResult(8L,71L,"other file",null);when(chunks.selectSearchResultsByIds(eq(1L),anyList())).thenReturn(List.of(db,wrong));
  try(var context=new AnnotationConfigApplicationContext()) {
   context.registerBean(EmbeddingService.class,()->embedding);context.registerBean(VectorStoreService.class,()->vectors);context.registerBean(FileMapper.class,()->files);context.registerBean(ChunkMapper.class,()->chunks);context.registerBean(RedisTemplate.class,()->redis);context.registerBean(VectorSearchServiceImpl.class);context.refresh();
   var search=context.getBean(VectorSearchServiceImpl.class);var result=search.searchForUser("q",5,1L);assertEquals(1,result.size());assertEquals("trusted saved body",result.get(0).getContent());assertEquals(.2,result.get(0).getScore());assertEquals(4,result.get(0).getChunkIndex());
  }
 }
 static class RecoveryFixture implements AutoCloseable {
  final IndexingCompletionStateTest.Fixture f=new IndexingCompletionStateTest.Fixture();final List<Runnable> queue=new ArrayList<>();final FileServiceImpl service;final AnnotationConfigApplicationContext context=new AnnotationConfigApplicationContext();
  RecoveryFixture(){f.old(7L);f.rows.get(7L).setStatus("FAILED");f.rows.get(7L).setFailureStage("INDEX");service=new FileServiceImpl(mock(DocumentService.class),f.oss,f.knowledge,f.files,f.chunks,queue::add,f.retrieval,f.store);service.setFileOperations(f.operations.ops);service.setIndexingService(new IndexingServiceImpl(f.embeddings,f.store,f.chunks,1));var props=context.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));context.registerBean(FileOperationClaims.class,()->f.operations.ops);context.refresh();}
  FileEntity row(){return f.rows.get(7L);}
  void expired(){row().setStatus("PROCESSING");row().setOperationKind("RETRY_INDEX");row().setClaimToken("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");row().setClaimUntil(f.operations.clock.minusSeconds(1));}
  public void close(){context.close();}
 }
 @Test void aNewRetryPersistsCompleteIdentityAndFiniteDatabaseLease() {
  try(var t=new RecoveryFixture()){assertDoesNotThrow(()->t.service.retryIndex(7L));assertEquals("RETRY_INDEX",t.row().getOperationKind());assertNotNull(t.row().getClaimToken());assertEquals(t.f.operations.clock.plusSeconds(900),t.row().getClaimUntil());assertEquals(1,t.queue.size());}
 }
 @Test void expiredSavedChunkRetryCanResumeAfterQueueLossAndOldQueueCannotCallProvider() {
  try(var t=new RecoveryFixture()){t.expired();String old=t.row().getClaimToken();assertDoesNotThrow(()->t.service.retryIndex(7L));assertNotEquals(old,t.row().getClaimToken());assertEquals(1,t.queue.size());assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));t.queue.remove(0).run();assertEquals("SUCCESS",t.row().getStatus());assertNull(t.row().getClaimToken());assertNull(t.row().getOperationKind());assertNull(t.row().getClaimUntil());}
 }
 @Test void queuedWorkerCannotReportSuccessIfCurrentSourceWasRemovedOrUnreadable() {
  for(boolean unreadable:List.of(false,true))try(var t=new RecoveryFixture()){assertDoesNotThrow(()->t.service.retryIndex(7L));if(unreadable)when(t.f.chunks.selectByFileId(7L)).thenThrow(new IllegalStateException("controlled source read failure"));else t.f.local.clear();clearInvocations(t.f.embeddings,t.f.store);t.queue.remove(0).run();assertEquals("FAILED",t.row().getStatus());assertEquals("INDEX",t.row().getFailureStage());verifyNoInteractions(t.f.embeddings,t.f.store);}
 }
 @Test void enabledMissingStructureFailsClosedButBasicListStillWorks() {
  try(var t=new RecoveryFixture()){t.f.operations.recoverySchema=false;assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));assertTrue(t.queue.isEmpty());assertEquals(1,t.service.listByKnowledgeId(10L).size());verifyNoInteractions(t.f.embeddings,t.f.store);}
 }
 @Test void lostQueueServiceReconstructionFencesOldRunnableBeforeAnyProvider() {
  try(var t=new RecoveryFixture()){t.service.retryIndex(7L);Runnable old=t.queue.remove(0);String a=t.row().getClaimToken();t.f.operations.clock=t.f.operations.clock.plusSeconds(901);var rebuilt=new FileServiceImpl(mock(DocumentService.class),t.f.oss,t.f.knowledge,t.f.files,t.f.chunks,t.queue::add,t.f.retrieval,t.f.store);rebuilt.setFileOperations(t.f.operations.ops);rebuilt.setIndexingService(new IndexingServiceImpl(t.f.embeddings,t.f.store,t.f.chunks,1));rebuilt.retryIndex(7L);String b=t.row().getClaimToken();assertNotEquals(a,b);clearInvocations(t.f.embeddings,t.f.store);old.run();assertEquals(b,t.row().getClaimToken());assertEquals("PROCESSING",t.row().getStatus());verifyNoInteractions(t.f.embeddings,t.f.store);t.queue.remove(0).run();assertEquals("SUCCESS",t.row().getStatus());}
 }
 @Test void malformedHistoricalOrUnexpiredProcessingNeverEnqueues() {
  for(String invalid:List.of("missing-kind","bad-kind","empty-token","short-token","missing-lease","unexpired"))try(var t=new RecoveryFixture()){t.expired();switch(invalid){case "missing-kind"->t.row().setOperationKind(null);case "bad-kind"->t.row().setOperationKind("CLEANUP");case "empty-token"->t.row().setClaimToken("");case "short-token"->t.row().setClaimToken("1-1-1-1-1");case "missing-lease"->t.row().setClaimUntil(null);case "unexpired"->t.row().setClaimUntil(t.f.operations.clock.plusSeconds(1));}assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));assertTrue(t.queue.isEmpty());verifyNoInteractions(t.f.embeddings,t.f.store);assertFalse(t.service.getFileById(7L).isIndexRetryAllowed());}
 }
 @Test void expiredLeaseCannotBeRenewedOrFinishedAndEmbeddingReturnCannotUpsert() {
  try(var t=new RecoveryFixture()){t.service.retryIndex(7L);var old=new FileOperationClaims.RetryClaim(7L,10L,1L,t.row().getClaimToken());when(t.f.embeddings.embedBatch(anyList())).thenAnswer(c->{t.f.operations.clock=t.f.operations.clock.plusSeconds(901);return List.of(new float[]{1});});clearInvocations(t.f.store);t.queue.remove(0).run();assertEquals("PROCESSING",t.row().getStatus());verifyNoInteractions(t.f.store);verify(t.f.embeddings,never()).embed(anyString());var until=t.row().getClaimUntil();assertThrows(CancellationException.class,()->t.f.operations.ops.checkActive(old));assertEquals(until,t.row().getClaimUntil());assertFalse(t.f.operations.ops.finishRecovery(old,"SUCCESS",null));assertFalse(t.f.operations.ops.finishRecovery(old,"FAILED","old failure"));}
 }
 @Test void executorRejectionCanOnlyFinishItsOwnLiveToken() {
  try(var t=new RecoveryFixture()){var rejected=new FileServiceImpl(mock(DocumentService.class),t.f.oss,t.f.knowledge,t.f.files,t.f.chunks,r->{t.f.operations.clock=t.f.operations.clock.plusSeconds(901);t.f.operations.ops.claimRecovery(7L,10L,1L);throw new java.util.concurrent.RejectedExecutionException("controlled rejection");},t.f.retrieval,t.f.store);rejected.setFileOperations(t.f.operations.ops);rejected.setIndexingService(new IndexingServiceImpl(t.f.embeddings,t.f.store,t.f.chunks,1));assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->rejected.retryIndex(7L));assertEquals("PROCESSING",t.row().getStatus());assertNotNull(t.row().getClaimToken());verifyNoInteractions(t.f.embeddings,t.f.store);}
 }
 @Test void currentFileOwnerAndSurvivingUserAreRequiredEvenForSuccessNoop() {
  try(var t=new RecoveryFixture()){t.row().setUserId(2L);assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));t.row().setUserId(1L);t.row().setStatus("SUCCESS");t.f.operations.ownerAlive=false;assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));assertTrue(t.queue.isEmpty());verifyNoInteractions(t.f.embeddings,t.f.store);}
 }
 @Test void fallbackCancellationAndFinalReadCancellationNeverBecomeProviderFailureFallback() {
  for(String phase:List.of("fallback-start","single-return","next-batch","final-read")) {
   var embedding=mock(EmbeddingService.class);var vectors=mock(VectorStoreService.class);var chunks=mock(ChunkMapper.class);var lost=new java.util.concurrent.atomic.AtomicBoolean();ChunkEntity one=new ChunkEntity();one.setId(1L);one.setContent("one");ChunkEntity two=new ChunkEntity();two.setId(2L);two.setContent("two");
   when(embedding.embedBatch(anyList())).thenAnswer(c->{if(phase.startsWith("fallback")||phase.equals("single-return")){if(phase.equals("fallback-start"))lost.set(true);throw new IllegalStateException("batch provider failure");}return List.of(new float[]{1});});
   when(embedding.embed(anyString())).thenAnswer(c->{lost.set(true);return new float[]{1};});doAnswer(c->{lost.set(true);return null;}).when(vectors).insertBatch(anyLong(),anyList(),anyList());
   assertThrows(CancellationException.class,()->new IndexingServiceImpl(embedding,vectors,chunks,1).indexChunks(7L,phase.equals("next-batch")?List.of(one,two):List.of(one),()->{if(lost.get())throw new CancellationException("lost task");}));
   verify(vectors,never()).insert(anyLong(),anyLong(),anyString(),any());verify(vectors,never()).countExisting(anyList());if(phase.equals("fallback-start"))verify(embedding,never()).embed(anyString());
  }
 }
 @Test void databaseReadFailureNeverFallsBackToProviderBodyAndInternalTokenIsNeverSerialized() {
  try(var t=new RecoveryFixture()){t.expired();var json=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(t.row());assertFalse(json.has("claimToken"));assertFalse(json.has("operationKind"));assertFalse(json.has("claimUntil"));}
  var embedding=mock(EmbeddingService.class);var vectors=mock(VectorStoreService.class);var files=mock(FileMapper.class);var chunks=mock(ChunkMapper.class);when(files.selectFileIdsByUserId(1L)).thenReturn(List.of(7L));when(embedding.embed(anyString())).thenReturn(new float[]{1});when(vectors.search(any(),anyInt(),anyString())).thenReturn(List.of(new SearchResult(7L,70L,"untrusted",.2)));when(chunks.selectSearchResultsByIds(eq(1L),anyList())).thenThrow(new IllegalStateException("DB unavailable"));var search=new VectorSearchServiceImpl(embedding,vectors,mock(RedisTemplate.class),files);search.setChunkMapper(chunks);assertThrows(IllegalStateException.class,()->search.searchForUser("q",5,1L));
 }
 @Test void cleanupCannotReuseResidualRetryMetadataAsANewRecoverableProcessingTask() {
  try(var t=new RecoveryFixture()){t.row().setOperationKind("RETRY_INDEX");t.row().setClaimToken("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");t.row().setClaimUntil(t.f.operations.clock.minusSeconds(1));t.f.operations.ops.claimCleanup(List.of(7L),10L);assertNull(t.row().getOperationKind());assertNull(t.row().getClaimToken());assertFalse(t.service.getFileById(7L).isIndexRetryAllowed());assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->t.service.retryIndex(7L));assertTrue(t.queue.isEmpty());verifyNoInteractions(t.f.embeddings,t.f.store);}
 }
 @Test void cancellationDuringFinalReadbackIsStillCancellation() {
  var embedding=mock(EmbeddingService.class);var vectors=mock(VectorStoreService.class);var chunks=mock(ChunkMapper.class);ChunkEntity row=new ChunkEntity();row.setId(1L);row.setContent("body");when(embedding.embedBatch(anyList())).thenReturn(List.of(new float[]{1}));when(vectors.countExisting(List.of(1L))).thenThrow(new CancellationException("readback task cancelled"));assertThrows(CancellationException.class,()->new IndexingServiceImpl(embedding,vectors,chunks,1).indexChunks(7L,List.of(row)));verify(embedding,never()).embed(anyString());
 }
 @Test void anUnconfirmedActivityReadCannotTurnIntoFallbackModelCalls() {
  try(var t=new RecoveryFixture()){var failNext=new java.util.concurrent.atomic.AtomicBoolean();when(t.f.files.lockRetryOwner(1L,10L)).thenAnswer(c->{if(failNext.getAndSet(false))throw new IllegalStateException("controlled transient activity lookup failure");return 1L;});when(t.f.embeddings.embedBatch(anyList())).thenAnswer(c->{failNext.set(true);return List.of(new float[]{1});});t.service.retryIndex(7L);clearInvocations(t.f.store);t.queue.remove(0).run();verify(t.f.embeddings,never()).embed(anyString());verifyNoInteractions(t.f.store);assertEquals("PROCESSING",t.row().getStatus());}
 }
}
