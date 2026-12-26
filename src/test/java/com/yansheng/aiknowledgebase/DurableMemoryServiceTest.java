package com.yansheng.aiknowledgebase;
import com.aliyun.dashvector.*;
import com.aliyun.dashvector.models.*;
import com.aliyun.dashvector.models.requests.*;
import com.aliyun.dashvector.common.ErrorCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.aliyun.dashvector.models.responses.Response;
import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.mapper.MemoryMapper;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.LongTermMemoryServiceImpl;
import org.junit.jupiter.api.*;
import org.mockito.MockedConstruction;
import org.springframework.beans.BeanUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class DurableMemoryServiceTest {
 @Test void enabledRealRememberRetainsPendingTextWhenProviderIsUnavailable() {
  try(Fixture f=new Fixture()) {
   f.wrapper(false);f.context.getBean(LongTermMemoryServiceImpl.class).remember(1L,"  keep\nbody  ");
   assertEquals(1,f.store.rows.size());MemoryEntity row=f.store.rows.values().iterator().next();
   assertEquals("  keep\nbody  ",row.getContent());assertEquals("PENDING",row.getSyncState());assertNotNull(row.getId());verifyNoInteractions(f.embeddings);assertEquals(0,f.clients.constructed().size());
  }
 }
 @Test void acceptReturnsCommittedIdDespiteProviderFailure() {
  try(Fixture f=new Fixture()) {
   var accepted=f.service.accept(1L,"durable first");assertNotNull(accepted.id());assertTrue(accepted.created());
   assertEquals("durable first",f.store.rows.get(accepted.id()).getContent());assertEquals("PENDING",f.store.rows.get(accepted.id()).getSyncState());verifyNoInteractions(f.embeddings);
  }
 }
 @Test void realRecallUsesReadyDatabaseTextInsteadOfProviderContent() {
  try(Fixture f=new Fixture()) {
   String id="11111111-1111-4111-8111-111111111111";f.store.seed(id,1L,"trusted DB body","READY");
   when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);when(f.provider.query(eq(1L),any(),anyInt())).thenReturn(List.of(new DurableMemoryVectorStore.Hit(id,0.1f)));
   f.wrapper(true);assertEquals(List.of("trusted DB body"),f.context.getBean(LongTermMemoryServiceImpl.class).recall(1L,"query",3));
  }
 }
 @Test void deletionClearsDatabaseBodyAndRetainsCompensationIdentityEvenWhenRemoteFails() {
  try(Fixture f=new Fixture()){String id="33333333-3333-4333-8333-333333333333";f.store.seed(id,1L,"private text","READY");f.service.delete(1L,id);assertNull(f.store.rows.get(id).getContent());assertNull(f.store.rows.get(id).getLiveMarker());assertEquals("DELETE_PENDING",f.store.rows.get(id).getSyncState());assertTrue(f.store.rows.containsKey(id));}
 }
 @Test void claimsFenceLateCompletionAndKeepRunningClaimDuringDeletion() {
  try(Fixture f=new Fixture()){String id="33333333-3333-4333-8333-333333333333";f.store.seed(id,1L,"private text","PENDING");MemoryEntity claim=f.persistence.claim(id,1L,300,true,false);assertNotNull(claim);assertNotNull(claim.getClaimToken());assertNull(f.persistence.claim(id,1L,300,true,false));f.persistence.delete(1L,id);assertFalse(f.persistence.finishIndex(claim));assertNull(f.store.rows.get(id).getContent());assertEquals("DELETE_PENDING",f.store.rows.get(id).getSyncState());}
 }
 @Test void failureRotationAtLimitOneDoesNotStarvePendingIndexBehindFailingDelete() {
  try(Fixture f=new Fixture()){String removed="33333333-3333-4333-8333-333333333333",pending="44444444-4444-4444-8444-444444444444";MemoryEntity tomb=f.store.seed(removed,1L,null,"DELETE_PENDING");tomb.setLiveMarker(null);f.store.seed(pending,1L,"new pending","PENDING");when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);assertEquals(1,f.service.retry(1L,1).processed());verifyNoInteractions(f.embeddings);assertEquals(1,f.service.retry(1L,1).processed());verify(f.embeddings,times(1)).embed("new pending");}
 }
 @Test void adminDeletionHooksClearBodiesEvenWithWritingModeOffAndRollbackGuards() {
  Store store=new Store();MemoryPersistence persistence=new MemoryPersistence(store.mapper,store.transactions);var adminMapper=mock(com.yansheng.aiknowledgebase.mapper.AdminMapper.class);var userMapper=mock(com.yansheng.aiknowledgebase.mapper.UserMapper.class);var admin=new com.yansheng.aiknowledgebase.service.impl.AdminServiceImpl("admin",adminMapper,userMapper);admin.setMemoryPersistence(persistence);
  UserEntity current=new UserEntity();current.setId(9L);current.setUsername("admin");com.yansheng.aiknowledgebase.utils.UserContext.set(current);
  var target=new com.yansheng.aiknowledgebase.vo.AdminUserVO();target.setId(2L);target.setUsername("target");target.setRole("user");when(adminMapper.selectUserById(2L)).thenReturn(target);when(adminMapper.deleteUser(2L)).thenAnswer(c->{store.users.remove(2L);return 1;});
  String id="22222222-2222-4222-8222-222222222222";store.seed(id,2L,"user secret","PENDING");
  try{admin.deleteUser(2L);assertNull(store.rows.get(id).getContent());assertTrue(store.rows.containsKey(id));assertFalse(store.users.contains(2L));}finally{com.yansheng.aiknowledgebase.utils.UserContext.remove();}
 }
 @Test void unknownLateUpsertRequeuesAnAlreadyConfirmedTombstoneWithoutRevivingText() {
  try(Fixture f=new Fixture()) {
   when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);when(f.provider.delete(anyString())).thenReturn(true);
   when(f.provider.upsert(any(),any())).thenAnswer(c->{MemoryEntity old=c.getArgument(0);f.store.clock=f.store.clock.plusSeconds(301);f.service.delete(1L,old.getId());assertEquals("DELETED",f.store.rows.get(old.getId()).getSyncState());throw new IllegalStateException("unknown result after physical write");});
   var accepted=f.service.accept(1L,"late body");assertNotNull(accepted.id());assertNull(f.store.rows.get(accepted.id()).getContent());assertEquals("DELETE_PENDING",f.store.rows.get(accepted.id()).getSyncState());
  }
 }
 @Test void exactDedupPreservesWhitespaceAndSurrogatesAndNeverImplicitlyRetries() {
  try(Fixture f=new Fixture()) {
   String body=" "+"a".repeat(197)+"😀tail";var a=f.service.accept(1L,body);var duplicate=f.service.accept(1L,body);
   assertEquals(a.id(),duplicate.id());assertFalse(duplicate.created());assertEquals(" "+"a".repeat(197)+"😀",f.store.rows.get(a.id()).getContent());verify(f.provider,times(1)).ensureAvailable(false);verifyNoInteractions(f.embeddings);
   f.store.present=false;assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->f.service.accept(1L,"missing schema"));assertEquals(1,f.store.rows.size());
  }
 }
 @Test void semanticCandidatesMustBeLiveReadyOwnedDatabaseRecordsAndQueryFailureStaysPending() {
  try(Fixture f=new Fixture()) {
   String ready="11111111-1111-4111-8111-111111111111",foreign="22222222-2222-4222-8222-222222222222";f.store.seed(ready,1L,"old body","READY");f.store.seed(foreign,2L,"foreign body","READY");
   var governed=new DurableMemoryService(f.persistence,f.provider,f.embeddings,true,true,.92f,0,0,200,300);when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);when(f.provider.upsert(any(),any())).thenReturn(true);
   when(f.provider.query(eq(1L),any(),anyInt())).thenReturn(List.of(new DurableMemoryVectorStore.Hit(foreign,0),new DurableMemoryVectorStore.Hit("unknown",0)));
   String permitted=governed.accept(1L,"valid different text").id();assertEquals("READY",f.store.rows.get(permitted).getSyncState());
   when(f.provider.query(eq(1L),any(),anyInt())).thenReturn(List.of(new DurableMemoryVectorStore.Hit(ready,0)));
   String duplicate=governed.accept(1L,"semantic duplicate").id();assertEquals("SEMANTIC_DUPLICATE",f.store.rows.get(duplicate).getDeletedReason());assertNull(f.store.rows.get(duplicate).getContent());
   clearInvocations(f.provider);when(f.provider.query(eq(1L),any(),anyInt())).thenThrow(new IllegalStateException("query private body"));String pending=governed.accept(1L,"must remain").id();assertEquals("PENDING",f.store.rows.get(pending).getSyncState());assertEquals("must remain",f.store.rows.get(pending).getContent());assertFalse(f.store.rows.get(pending).getLastError().contains("private body"));verify(f.provider,never()).upsert(any(),any());
  }
 }
 @Test void retryPreservesAcceptedBodyWhenOnlySemanticMatchWasDeletedBeforeTheDecision() {
  try (Fixture f = new Fixture()) {
   var service = new DurableMemoryService(f.persistence, f.provider, f.embeddings, true, true, .92f, 0, 0, 200, 300);
   when(f.provider.ensureAvailable(false)).thenReturn(true, false);
   when(f.provider.ensureAvailable(true)).thenReturn(true);
   when(f.provider.upsert(any(), any())).thenReturn(true);
   String oldId = service.accept(1L, "old body").id();
   assertEquals("READY", f.persistence.current(oldId).getSyncState());
   String body = "keep the separately accepted body";
   var accepted = service.accept(1L, body);
   assertTrue(accepted.created());
   assertEquals("PENDING", f.persistence.current(accepted.id()).getSyncState());

   // Interleave a committed user deletion before the retry's next DB transaction takes its lock.
   Runnable deleteMatch = () -> {
    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    var deleted = service.delete(1L, oldId);
    assertEquals("USER", deleted.deletedReason());
    assertNull(deleted.content());
    var live = service.list(1L, 1, 10, false).list();
    assertEquals(1, live.size());
    assertEquals(accepted.id(), live.get(0).id());
    assertEquals(body, live.get(0).content());
   };
   when(f.provider.query(eq(1L), any(), anyInt())).thenAnswer(call -> {
    f.store.beforeNextTransaction = deleteMatch;
    return List.of(new DurableMemoryVectorStore.Hit(oldId, 0));
   });

   assertEquals(1, service.retry(1L, 1).processed());
   assertEquals("USER", f.persistence.current(oldId).getDeletedReason());
   var retained = f.persistence.current(accepted.id());
   assertEquals(body, retained.getContent(), "retry left the accepted record with reason " + retained.getDeletedReason());
   assertNull(retained.getDeletedReason());
  }
 }
 @ParameterizedTest
 @ValueSource(booleans = {false, true})
 void retryNeedsAtLeastOneStillEligibleSemanticMatch(boolean hasSurvivor) {
  try (Fixture f = new Fixture()) {
   var service = new DurableMemoryService(f.persistence, f.provider, f.embeddings, true, true, .92f, 0, 0, 200, 300);
   String expiring = "11111111-1111-4111-8111-111111111111";
   String other = "22222222-2222-4222-8222-222222222222";
   f.store.seed(expiring, 1L, "short-lived match", "READY").setExpiresAt(f.store.clock.plusSeconds(30));
   f.store.seed(other, hasSurvivor ? 1L : 2L, "other match", "READY");
   String body = "accepted while the provider was unavailable";
   String id = service.accept(1L, body).id();
   when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);
   when(f.provider.upsert(any(), any())).thenReturn(true);
   when(f.provider.query(eq(1L), any(), anyInt())).thenAnswer(call -> {
    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    f.store.beforeNextTransaction = () -> f.store.clock = f.store.clock.plusSeconds(40);
    return List.of(new DurableMemoryVectorStore.Hit(expiring, 0), new DurableMemoryVectorStore.Hit(other, 0),
        new DurableMemoryVectorStore.Hit(id, 0));
   });
   assertEquals(1, service.retry(1L, 1).processed());
   MemoryEntity row = f.persistence.current(id);
   if (hasSurvivor) {
    assertNull(row.getContent());
    assertEquals("SEMANTIC_DUPLICATE", row.getDeletedReason());
    assertEquals("other match", f.persistence.current(other).getContent());
    verify(f.provider, never()).upsert(any(), any());
   } else {
    assertEquals(body, row.getContent(), "expired, foreign and self hits cannot discard an accepted body");
    assertNull(row.getDeletedReason());
    service.retry(1L, 20);
    assertEquals("READY", f.persistence.current(id).getSyncState(), "the next explicit retry can finish indexing");
    assertEquals(body, f.persistence.current(id).getContent());
   }
  }
 }
 @Test void semanticMatchCannotStealAReplacementIndexingLease() {
  try (Fixture f = new Fixture()) {
   var service = new DurableMemoryService(f.persistence, f.provider, f.embeddings, true, true, .92f, 0, 0, 200, 300);
   String match = "11111111-1111-4111-8111-111111111111";
   f.store.seed(match, 1L, "live match", "READY");
   String body = "still belongs to the newer claim";
   String id = service.accept(1L, body).id();
   var replacement = new java.util.concurrent.atomic.AtomicReference<MemoryEntity>();
   when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);
   when(f.provider.query(eq(1L), any(), anyInt())).thenAnswer(call -> {
    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    if (replacement.get() == null) f.store.beforeNextTransaction = () -> {
     f.store.clock = f.store.clock.plusSeconds(301);
     replacement.set(f.persistence.claim(id, 1L, 300, true, false));
    };
    return List.of(new DurableMemoryVectorStore.Hit(match, 0));
   });
   assertEquals(1, service.retry(1L, 1).pending());
   MemoryEntity row = f.persistence.current(id);
   assertNotNull(replacement.get());
   assertEquals(replacement.get().getClaimToken(), row.getClaimToken());
   assertEquals(body, row.getContent());
   assertNull(row.getDeletedReason());
   verify(f.provider, never()).upsert(any(), any());
   f.store.clock = f.store.clock.plusSeconds(301);
   assertEquals(1, service.retry(1L, 1).processed());
   assertEquals("SEMANTIC_DUPLICATE", f.persistence.current(id).getDeletedReason());
  }
 }
 @Test void readyRetryHasNoEmbeddingAndDeletionClearsPreviousSensitiveError() {
  try(Fixture f=new Fixture()) {
   String id="11111111-1111-4111-8111-111111111111";MemoryEntity row=f.store.seed(id,1L,"private body","READY");row.setLastError("legacy private body");assertEquals(0,f.service.retry(1L,20).processed());verifyNoInteractions(f.provider,f.embeddings);
   f.persistence.delete(1L,id);assertNull(f.store.rows.get(id).getContent());assertNull(f.store.rows.get(id).getLastError());
  }
 }
 @ParameterizedTest @ValueSource(strings={"null","failed","empty","wrong-id","item-failed","fetch-null","fetch-failed","fetch-missing","fetch-owner","fetch-hash"})
 void sdkUpsertNeedsSuccessfulTargetAndMatchingFetch(String mode) {
  try(SdkFixture f=new SdkFixture()) {
   assertTrue(f.provider.ensureAvailable(false));MemoryEntity row=f.row();
   if(mode.equals("null"))when(f.collection.upsert(any(UpsertDocRequest.class))).thenReturn(null);
   else if(mode.equals("failed"))when(f.collection.upsert(any(UpsertDocRequest.class))).thenReturn(Response.create(500,"failed","fixture",List.of()));
   else if(mode.equals("empty"))when(f.collection.upsert(any(UpsertDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",List.of()));
   else if(mode.equals("wrong-id")||mode.equals("item-failed"))when(f.collection.upsert(any(UpsertDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",List.of(DocOpResult.builder().id(mode.equals("wrong-id")?"wrong":row.getId()).code(mode.equals("item-failed")?1:0).build())));
   else if(mode.equals("fetch-null"))when(f.collection.fetch(any(FetchDocRequest.class))).thenReturn(null);
   else if(mode.equals("fetch-failed"))when(f.collection.fetch(any(FetchDocRequest.class))).thenReturn(Response.create(500,"failed","fixture",Map.of()));
   else if(mode.equals("fetch-missing"))when(f.collection.fetch(any(FetchDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",Map.of()));
   else when(f.collection.fetch(any(FetchDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",Map.of(row.getId(),Doc.builder().id(row.getId()).field("user_id",mode.equals("fetch-owner")?2L:1L).field("content_hash",mode.equals("fetch-hash")?"bad":row.getContentHash()).build())));
   assertFalse(f.provider.upsert(row,new float[]{1,0}));
  }
 }
 @Test void sdkStoresOnlyMetadataWithStableIdAndDeleteNeedsSuccessfulEmptyFetch() {
  try(SdkFixture f=new SdkFixture()) {
   assertTrue(f.provider.ensureAvailable(false));MemoryEntity row=f.row();assertTrue(f.provider.upsert(row,new float[]{1,0}));assertEquals(Set.of("user_id","content_hash","created_at"),f.remote.get(row.getId()).getFields().keySet());assertFalse(f.remote.get(row.getId()).getFields().containsKey("content"));
   when(f.collection.delete(any(DeleteDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",List.of(DocOpResult.builder().id(row.getId()).code(0).build())));assertFalse(f.provider.delete(row.getId()));assertNotNull(f.remote.get(row.getId()));
   when(f.collection.delete(any(DeleteDocRequest.class))).thenAnswer(c->{f.remote.clear();return Response.create(0,"OK","fixture",List.of(DocOpResult.builder().id(row.getId()).code(0).build()));});assertTrue(f.provider.delete(row.getId()));assertTrue(f.provider.delete(row.getId()));
   when(f.collection.fetch(any(FetchDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",null));assertFalse(f.provider.delete(row.getId()));
  }
 }
 @Test void sdkLazyInitializationIsExactAndOnlyExplicitRetryReinitializes() {
  try(SdkFixture f=new SdkFixture()) {
   f.describe=Response.create(403,"denied","fixture",null);assertFalse(f.provider.ensureAvailable(false));assertFalse(f.provider.ensureAvailable(false));assertEquals(1,f.clients.constructed().size());
   f.describe=Response.create(ErrorCode.INEXISTENT_COLLECTION.getCode(),"missing","fixture",null);assertTrue(f.provider.ensureAvailable(true));assertEquals(2,f.clients.constructed().size());var client=f.clients.constructed().get(1);var request=org.mockito.ArgumentCaptor.forClass(CreateCollectionRequest.class);verify(client).create(request.capture());assertEquals("long_term_memory_durable",request.getValue().getName());assertEquals(2,request.getValue().getDimension());assertEquals(30,request.getValue().getTimeout());
  }
 }
 @Test void enabledAdminWithMissingPersistenceDependencyFailsClosed() {
  var admins=mock(com.yansheng.aiknowledgebase.mapper.AdminMapper.class);var users=mock(com.yansheng.aiknowledgebase.mapper.UserMapper.class);
  try(var context=new AnnotationConfigApplicationContext()) {
   var props=context.getEnvironment().getPropertySources();props.remove("systemProperties");props.remove("systemEnvironment");props.addFirst(new MapPropertySource("controlled",Map.of("memory.persistence.enabled","true","admin.usernames","admin")));
   context.registerBean(com.yansheng.aiknowledgebase.mapper.AdminMapper.class,()->admins);context.registerBean(com.yansheng.aiknowledgebase.mapper.UserMapper.class,()->users);context.registerBean(com.yansheng.aiknowledgebase.service.impl.AdminServiceImpl.class);context.refresh();
   UserEntity actor=new UserEntity();actor.setId(9L);actor.setUsername("admin");com.yansheng.aiknowledgebase.utils.UserContext.set(actor);
   assertEquals("记忆持久化暂不可用",assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,()->context.getBean(com.yansheng.aiknowledgebase.service.impl.AdminServiceImpl.class).deleteUser(2L)).getMessage());verifyNoInteractions(admins);
  }finally{com.yansheng.aiknowledgebase.utils.UserContext.remove();}
 }
 static class SdkFixture implements AutoCloseable {
  final DashVectorCollection collection=mock(DashVectorCollection.class);final Map<String,Doc> remote=new HashMap<>();final DurableMemoryVectorStore provider=new DurableMemoryVectorStore("offline","offline",2);final MockedConstruction<DashVectorClient> clients;Response<CollectionMeta> describe;
  SdkFixture(){CollectionMeta meta=mock(CollectionMeta.class);when(meta.getDimension()).thenReturn(2);when(meta.getStatus()).thenReturn("SERVING");when(collection.isSuccess()).thenReturn(true);when(collection.getCollectionMeta()).thenReturn(meta);describe=Response.create(0,"OK","fixture",meta);
   clients=mockConstruction(DashVectorClient.class,(client,c)->{when(client.describe("long_term_memory_durable")).thenAnswer(x->describe);when(client.get("long_term_memory_durable")).thenReturn(collection);when(client.create(any(CreateCollectionRequest.class))).thenReturn(Response.create(0,"OK","fixture",null));});
   when(collection.upsert(any(UpsertDocRequest.class))).thenAnswer(c->{UpsertDocRequest request=c.getArgument(0);List<DocOpResult> ops=new ArrayList<>();for(Doc doc:request.getDocs()){remote.put(doc.getId(),doc);ops.add(DocOpResult.builder().id(doc.getId()).code(0).build());}return Response.create(0,"OK","fixture",ops);});
   when(collection.fetch(any(FetchDocRequest.class))).thenAnswer(c->{FetchDocRequest request=c.getArgument(0);Map<String,Doc> found=new HashMap<>();for(String id:request.getIds())if(remote.containsKey(id))found.put(id,remote.get(id));return Response.create(0,"OK","fixture",found);});
  }
  MemoryEntity row(){MemoryEntity row=new MemoryEntity();row.setId("11111111-1111-4111-8111-111111111111");row.setUserId(1L);row.setContent("never sent");row.setContentHash("a".repeat(64));row.setCreatedAt(LocalDateTime.of(2026,10,30,12,0));return row;}
  public void close(){clients.close();}
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void olderEmptyDeleteConfirmationCannotClearNewLateWriteMarker(boolean successfulOldWrite) {
  try(Fixture f=new Fixture()) {
   String id=f.persistence.accept(1L,"late body",200,false,0,0).id();MemoryEntity old=f.persistence.claim(id,1L,300,true,false);f.store.clock=f.store.clock.plusSeconds(301);
   Set<String> remote=new HashSet<>(Set.of(id));when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);
   when(f.provider.delete(id)).thenAnswer(c->{
    remote.remove(id);assertTrue(remote.isEmpty());MemoryEntity deleting=DurableMemoryServiceTest.Store.copy(f.store.rows.get(id));assertNotEquals(old.getClaimToken(),deleting.getClaimToken());
    remote.add(id);if(successfulOldWrite)assertFalse(f.persistence.finishIndex(old));else f.persistence.fail(old,"索引结果未知，待显式补偿");
    assertEquals(deleting.getClaimToken(),f.store.rows.get(id).getClaimToken(),"late write must not steal deletion token");return true;
   });
   var result=f.service.delete(1L,id);assertEquals("DELETE_PENDING",result.state(),"old empty fetch cannot confirm a newer late write");assertNull(result.content());assertTrue(remote.contains(id));assertTrue(f.service.recall(1L,"query",3).isEmpty());
   doAnswer(c->{remote.remove(id);return true;}).when(f.provider).delete(id);assertEquals(1,f.service.retry(1L,1).deleted());assertEquals("DELETED",f.store.rows.get(id).getSyncState());assertTrue(remote.isEmpty());
  }
 }
 static class Fixture implements AutoCloseable {
  final Store store=new Store();final EmbeddingService embeddings=mock(EmbeddingService.class);final DurableMemoryVectorStore provider=mock(DurableMemoryVectorStore.class);
  final MemoryPersistence persistence=new MemoryPersistence(store.mapper,store.transactions);
  final DurableMemoryService service=new DurableMemoryService(persistence,provider,embeddings,true,false,.92f,2,180,200,300);
  AnnotationConfigApplicationContext context;MockedConstruction<DashVectorClient> clients;
  Fixture(){when(embeddings.embed(anyString())).thenReturn(new float[]{1f,0f});}
  void wrapper(boolean ready) {
   DashVectorCollection old=mock(DashVectorCollection.class);CollectionMeta meta=mock(CollectionMeta.class);when(meta.getDimension()).thenReturn(1024);when(meta.getStatus()).thenReturn("SERVING");when(old.isSuccess()).thenReturn(true);when(old.getCollectionMeta()).thenReturn(meta);
   when(old.query(any(QueryDocRequest.class))).thenReturn(Response.create(0,"OK","fixture",List.of(Doc.builder().id("11111111-1111-4111-8111-111111111111").field("content","provider lie").build())));
   clients=mockConstruction(DashVectorClient.class,(client,c)->{if(ready){when(client.describe(anyString())).thenReturn(Response.create(0,"OK","fixture",meta));when(client.get(anyString())).thenReturn(old);}else when(client.describe(anyString())).thenThrow(new IllegalStateException("controlled offline provider"));});
   context=new AnnotationConfigApplicationContext();var properties=context.getEnvironment().getPropertySources();properties.remove("systemEnvironment");properties.remove("systemProperties");properties.addFirst(new MapPropertySource("memory-fixture",Map.of("memory.persistence.enabled","true","spring.ai.dashscope.embedding.options.dimensions","1024","dashvector.api-key","offline-fixture","dashvector.endpoint","offline-fixture")));
   context.registerBean(EmbeddingService.class,()->embeddings);context.registerBean(DurableMemoryService.class,()->service);context.registerBean(MemoryPersistence.class,()->persistence);context.registerBean(LongTermMemoryServiceImpl.class);context.refresh();
  }
  public void close(){if(context!=null)context.close();if(clients!=null)clients.close();}
 }
 static class Store {
  final MemoryMapper mapper=mock(MemoryMapper.class);final Map<String,MemoryEntity> rows=new LinkedHashMap<>();final Set<Long> users=new HashSet<>(Set.of(1L,2L,9L));
  boolean present=true,compatible=true;LocalDateTime clock=LocalDateTime.of(2026,10,30,12,0);final ReentrantLock lock=new ReentrantLock();Map<String,MemoryEntity> saved;Set<Long> savedUsers;
  Runnable beforeNextTransaction;
  final PlatformTransactionManager transactions=new PlatformTransactionManager(){
   public TransactionStatus getTransaction(TransactionDefinition d){
    Runnable beforeLock = beforeNextTransaction;
    beforeNextTransaction = null;
    if (beforeLock != null) beforeLock.run();
    lock.lock();saved=new LinkedHashMap<>();rows.forEach((id,row)->saved.put(id,copy(row)));savedUsers=new HashSet<>(users);TransactionSynchronizationManager.setActualTransactionActive(true);return new SimpleTransactionStatus();
   }
   public void commit(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);lock.unlock();}
   public void rollback(TransactionStatus s){rows.clear();saved.forEach((id,row)->rows.put(id,copy(row)));users.clear();users.addAll(savedUsers);TransactionSynchronizationManager.setActualTransactionActive(false);lock.unlock();}
  };
  Store(){
   when(mapper.tableCount()).thenAnswer(c->present?1:0);when(mapper.schemaAvailable()).thenAnswer(c->compatible);when(mapper.userExists(anyLong())).thenAnswer(c->users.contains(c.getArgument(0)));when(mapper.lockUser(anyLong())).thenAnswer(c->users.contains(c.getArgument(0))?c.getArgument(0):null);when(mapper.now()).thenAnswer(c->clock);
   when(mapper.selectAny(anyString())).thenAnswer(c->copy(rows.get(c.getArgument(0))));when(mapper.lockRecord(anyString())).thenAnswer(c->copy(rows.get(c.getArgument(0))));
   when(mapper.insert(any(),anyInt())).thenAnswer(c->{MemoryEntity row=copy(c.getArgument(0));row.setLiveMarker(1);row.setSyncState("PENDING");row.setCreatedAt(tick());row.setUpdatedAt(clock);row.setAttemptCount(0);int days=c.getArgument(1);row.setExpiresAt(days>0?clock.plusDays(days):null);rows.put(row.getId(),row);return 1;});
   when(mapper.findLive(anyLong(),anyString())).thenAnswer(c->rows.values().stream().filter(row->Objects.equals(row.getUserId(),c.getArgument(0))&&Objects.equals(row.getContentHash(),c.getArgument(1))&&visible(row)).findFirst().map(Store::copy).orElse(null));
   when(mapper.expire(anyLong())).thenAnswer(c->{int count=0;for(MemoryEntity row:rows.values())if(Objects.equals(row.getUserId(),c.getArgument(0))&&row.getLiveMarker()!=null&&row.getExpiresAt()!=null&&!row.getExpiresAt().isAfter(clock)){clear(row,"TTL");count++;}return count;});
   when(mapper.countLive(anyLong())).thenAnswer(c->rows.values().stream().filter(row->Objects.equals(row.getUserId(),c.getArgument(0))&&visible(row)).count());
   when(mapper.oldest(anyLong(),anyInt())).thenAnswer(c->rows.values().stream().filter(row->Objects.equals(row.getUserId(),c.getArgument(0))&&visible(row)).sorted(Comparator.comparing(MemoryEntity::getCreatedAt).thenComparing(MemoryEntity::getId)).limit(c.<Integer>getArgument(1)).map(Store::copy).toList());
   when(mapper.tombstone(anyString(),anyLong(),anyString())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(row==null||!Objects.equals(row.getUserId(),c.getArgument(1)))return 0;if(row.getLiveMarker()!=null)clear(row,c.getArgument(2));return 1;});
   when(mapper.tombstoneUser(anyLong())).thenAnswer(c->{int count=0;for(MemoryEntity row:rows.values())if(Objects.equals(row.getUserId(),c.getArgument(0))){clear(row,"USER_DELETED");count++;}return count;});
   when(mapper.busyCount(anyLong())).thenAnswer(c->(int)rows.values().stream().filter(row->Objects.equals(row.getUserId(),c.getArgument(0))&&row.getClaimToken()!=null&&row.getClaimUntil()!=null&&row.getClaimUntil().isAfter(clock)).count());
   when(mapper.claim(anyString(),anyLong(),anyString(),anyInt(),anyBoolean())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(row==null||!Objects.equals(row.getUserId(),c.getArgument(1)))return 0;boolean explicit=c.getArgument(4);if(row.getClaimToken()!=null&&(!explicit||row.getClaimUntil().isAfter(clock)))return 0;row.setClaimToken(c.getArgument(2));row.setClaimUntil(clock.plusSeconds(c.<Integer>getArgument(3)));row.setAttemptCount(row.getAttemptCount()+1);row.setUpdatedAt(advance(row));return 1;});
   when(mapper.finishIndex(anyString(),anyLong(),anyString())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(!claimMatches(row,c.getArgument(2))||!visible(row)||!users.contains(row.getUserId()))return 0;row.setSyncState("READY");row.setClaimToken(null);row.setClaimUntil(null);row.setLastError(null);row.setUpdatedAt(advance(row));return 1;});
   when(mapper.finishDelete(anyString(),anyLong(),anyString(),any(LocalDateTime.class))).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(!claimMatches(row,c.getArgument(2))||row.getLiveMarker()!=null||!Objects.equals(row.getUpdatedAt(),c.getArgument(3)))return 0;row.setSyncState("DELETED");row.setClaimToken(null);row.setClaimUntil(null);row.setLastError(null);row.setUpdatedAt(advance(row));return 1;});
   when(mapper.release(anyString(),anyLong(),anyString(),anyString())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(row==null||!Objects.equals(row.getClaimToken(),c.getArgument(2)))return 0;row.setSyncState(row.getLiveMarker()==null?"DELETE_PENDING":"PENDING");row.setClaimToken(null);row.setClaimUntil(null);row.setLastError(c.getArgument(3));row.setUpdatedAt(advance(row));return 1;});
   when(mapper.flagTombstone(anyString(),anyLong())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(row==null||row.getLiveMarker()!=null)return 0;row.setSyncState("DELETE_PENDING");row.setUpdatedAt(advance(row));return 1;});
   when(mapper.semanticDuplicate(anyString(),anyLong(),anyString())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(!claimMatches(row,c.getArgument(2))||!visible(row))return 0;clear(row,"SEMANTIC_DUPLICATE");row.setClaimToken(null);row.setClaimUntil(null);return 1;});
   when(mapper.candidates(nullable(Long.class),anyBoolean(),anyInt())).thenAnswer(c->{Long user=c.getArgument(0);boolean only=c.getArgument(1);Comparator<MemoryEntity> order=Comparator.comparingInt((MemoryEntity row)->!only&&"DELETED".equals(row.getSyncState())?1:0).thenComparing(MemoryEntity::getUpdatedAt).thenComparing(MemoryEntity::getId);return rows.values().stream().filter(row->(user==null||user.equals(row.getUserId()))&&(only?row.getLiveMarker()==null:!"READY".equals(row.getSyncState()))).sorted(order).limit(c.<Integer>getArgument(2)).map(Store::copy).toList();});
   when(mapper.page(anyLong(),anyBoolean(),anyInt(),anyLong())).thenAnswer(c->{Long user=c.getArgument(0);boolean deleted=c.getArgument(1);return rows.values().stream().filter(row->user.equals(row.getUserId())&&(deleted||visible(row))).sorted(Comparator.comparing(MemoryEntity::getCreatedAt).thenComparing(MemoryEntity::getId)).skip(c.<Long>getArgument(3)).limit(c.<Integer>getArgument(2)).map(Store::copy).toList();});
   when(mapper.countPage(anyLong(),anyBoolean())).thenAnswer(c->rows.values().stream().filter(row->Objects.equals(c.getArgument(0),row.getUserId())&&(c.<Boolean>getArgument(1)||visible(row))).count());
   when(mapper.pageSearch(anyLong(),anyBoolean(),anyString(),anyInt(),anyLong())).thenAnswer(c->{Long user=c.getArgument(0);String literal=unescapeLike(c.getArgument(2));return rows.values().stream().filter(row->user.equals(row.getUserId())&&visible(row)&&row.getContent().contains(literal)).sorted(Comparator.comparing(MemoryEntity::getCreatedAt).thenComparing(MemoryEntity::getId)).skip(c.<Long>getArgument(4)).limit(c.<Integer>getArgument(3)).map(Store::copy).toList();});
   when(mapper.countPageSearch(anyLong(),anyBoolean(),anyString())).thenAnswer(c->{Long user=c.getArgument(0);String literal=unescapeLike(c.getArgument(2));return rows.values().stream().filter(row->user.equals(row.getUserId())&&visible(row)&&row.getContent().contains(literal)).count();});
   when(mapper.updateContent(anyString(),anyLong(),anyString(),anyString())).thenAnswer(c->{MemoryEntity row=rows.get(c.getArgument(0));if(row==null||!Objects.equals(row.getUserId(),c.getArgument(1))||row.getLiveMarker()==null)return 0;String newHash=c.getArgument(3);boolean dup=rows.values().stream().anyMatch(other->!other.getId().equals(row.getId())&&Objects.equals(other.getUserId(),row.getUserId())&&other.getLiveMarker()!=null&&Objects.equals(other.getContentHash(),newHash));if(dup)throw new org.springframework.dao.DuplicateKeyException("uk_durable_live");row.setContent(c.getArgument(2));row.setContentHash(newHash);row.setSyncState("PENDING");row.setClaimToken(null);row.setClaimUntil(null);row.setAttemptCount(0);row.setLastError(null);row.setUpdatedAt(advance(row));return 1;});
   when(mapper.visibleReady(anyLong(),anyList())).thenAnswer(c->{Long user=c.getArgument(0);List<String> ids=c.getArgument(1);return rows.values().stream().filter(row->ids.contains(row.getId())&&user.equals(row.getUserId())&&visible(row)&&"READY".equals(row.getSyncState())&&users.contains(user)).map(Store::copy).toList();});
  }
  boolean claimMatches(MemoryEntity row,String token){return row!=null&&Objects.equals(token,row.getClaimToken())&&row.getClaimUntil()!=null&&row.getClaimUntil().isAfter(clock);}
  void clear(MemoryEntity row,String reason){row.setLastError(null);row.setLiveMarker(null);row.setContent(null);row.setSyncState("DELETE_PENDING");if(row.getDeletedAt()==null)row.setDeletedAt(tick());if(row.getDeletedReason()==null)row.setDeletedReason(reason);row.setUpdatedAt(advance(row));}
  LocalDateTime advance(MemoryEntity row){LocalDateTime now=tick();return row.getUpdatedAt()==null||now.isAfter(row.getUpdatedAt())?now:row.getUpdatedAt().plusNanos(1000);}
  LocalDateTime tick(){clock=clock.plusNanos(1000);return clock;}
  boolean visible(MemoryEntity row){return row.getLiveMarker()!=null&&row.getContent()!=null&&(row.getExpiresAt()==null||row.getExpiresAt().isAfter(clock));}
  MemoryEntity seed(String id,Long user,String text,String state){MemoryEntity row=new MemoryEntity();row.setId(id);row.setUserId(user);row.setContent(text);row.setContentHash("f".repeat(64));row.setLiveMarker(1);row.setSyncState(state);row.setCreatedAt(tick());row.setUpdatedAt(clock);row.setAttemptCount(0);rows.put(id,row);return row;}
  static MemoryEntity copy(MemoryEntity row){if(row==null)return null;MemoryEntity copy=new MemoryEntity();BeanUtils.copyProperties(row,copy);return copy;}
  static String unescapeLike(String escaped){StringBuilder sb=new StringBuilder();for(int i=0;i<escaped.length();i++){char c=escaped.charAt(i);if(c=='\\'&&i+1<escaped.length()){sb.append(escaped.charAt(++i));}else{sb.append(c);}}return sb.toString();}
 }

 @Test void statusIncludesDetailedConfigAndUnavailableReasons() {
  try (Fixture f = new Fixture()) {
   Map<String, Object> ok = f.service.status(1L);
   assertEquals(true, ok.get("enabled"));
   assertEquals(true, ok.get("available"));
   assertNull(ok.get("reason"));
   assertEquals(200, ok.get("maxLength"));
   assertEquals(2, ok.get("maxPerUser"));
   assertEquals(false, ok.get("governanceEnabled"));

   f.store.present = false;
   Map<String, Object> missing = f.service.status(1L);
   assertEquals(true, missing.get("enabled"));
   assertEquals(false, missing.get("available"));
   assertEquals("table_missing", missing.get("reason"));

   f.store.present = true;
   var disabled = new DurableMemoryService(f.persistence, f.provider, f.embeddings, false, true, 0.92f, 500, 180, 200, 300);
   Map<String, Object> off = disabled.status(1L);
   assertEquals(false, off.get("enabled"));
   assertEquals(false, off.get("available"));
   assertEquals("disabled", off.get("reason"));
   assertEquals(500, off.get("maxPerUser"));
   assertEquals(true, off.get("governanceEnabled"));

   var badConfig = new DurableMemoryService(f.persistence, f.provider, f.embeddings, true, true, 0.92f, 500, 180, 0, 300);
   Map<String, Object> invalid = badConfig.status(1L);
   assertEquals("config_invalid", invalid.get("reason"));
   assertEquals(false, invalid.get("available"));
  }
 }

 @Test void listReturnsDegradedEmptyPageWhenUnavailableAndEscapesLikeWildcards() {
  try (Fixture f = new Fixture()) {
   f.store.present = false;
   var degraded = f.service.list(1L, 0, 500, false, null);
   assertFalse(degraded.available());
   assertEquals(1, degraded.page());
   assertEquals(100, degraded.size());
   assertEquals(0L, degraded.total());
   assertTrue(degraded.list().isEmpty());

   f.store.users.remove(1L);
   assertEquals("用户不存在或已失效",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.list(1L, 1, 10, false, null)).getMessage());

   f.store.users.add(1L);
   f.store.present = true;
   f.service.create(1L, "100%_literal\\path");
   f.service.create(1L, "100X_literal_other");

   var filtered = f.service.list(1L, 1, 10, false, "  100%_literal\\  ");
   assertTrue(filtered.available());
   assertEquals(1L, filtered.total());
   assertEquals(1, filtered.list().size());
   assertEquals("100%_literal\\path", filtered.list().get(0).content());
   verify(f.store.mapper).pageSearch(1L, false, "100\\%\\_literal\\\\", 10, 0L);
  }
 }

 @Test void createAndEditEnforceValidationOrderingIdempotencyDedupAndReindex() {
  try (Fixture f = new Fixture()) {
   when(f.provider.ensureAvailable(anyBoolean())).thenReturn(true);
   when(f.provider.upsert(any(), any())).thenReturn(true);

   assertEquals("记忆内容不能为空",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.create(1L, "   ")).getMessage());
   assertEquals("记忆内容不能超过 200 字",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.create(1L, "x".repeat(201))).getMessage());

   var created = f.service.create(1L, "  first memory  ");
   assertEquals("first memory", created.content());
   assertEquals("READY", created.state());
   verify(f.embeddings, times(1)).embed("first memory");
   verify(f.provider, times(1)).upsert(any(), any());

   // Unchanged trimmed content is idempotent: no update or re-embedding.
   clearInvocations(f.embeddings, f.provider, f.store.mapper);
   var same = f.service.edit(1L, created.id(), " first memory ");
   assertEquals("first memory", same.content());
   assertEquals("READY", same.state());
   verifyNoInteractions(f.embeddings, f.provider);
   verify(f.store.mapper, never()).updateContent(anyString(), anyLong(), anyString(), anyString());

   // Editing clears old claim_token, resets PENDING, and re-embeds + upserts with the same id.
   f.store.rows.get(created.id()).setClaimToken("stale-lease-token");
   f.store.rows.get(created.id()).setClaimUntil(f.store.clock.plusSeconds(120));
   var updated = f.service.edit(1L, created.id(), "  edited memory  ");
   assertEquals(created.id(), updated.id());
   assertEquals("edited memory", updated.content());
   assertEquals("READY", updated.state());
   assertNull(f.store.rows.get(created.id()).getClaimToken());
   verify(f.embeddings, times(1)).embed("edited memory");
   verify(f.provider, times(1)).upsert(argThat(r -> created.id().equals(r.getId())), any());

   // Duplicate content against another live record is rejected.
   var second = f.service.create(1L, "second memory");
   assertEquals("已存在相同内容的记忆",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.edit(1L, second.id(), "edited memory")).getMessage());

   // Cross-user edit is rejected.
   assertEquals("记忆不存在或无权访问",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.edit(2L, created.id(), "hijack")).getMessage());

   // Order: requireAvailable -> isValidMemoryId -> content validation.
   clearInvocations(f.store.mapper);
   for (String badId : new String[]{"测试", "id-🚀", "   ", "a".repeat(37)}) {
    assertEquals("记忆不存在或无权访问",
            assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                    () -> f.service.edit(1L, badId, "")).getMessage());
   }
   verify(f.store.mapper, never()).lockRecord(any());

   assertEquals("记忆内容不能为空",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.edit(1L, created.id(), "   ")).getMessage());

   f.store.present = false;
   assertEquals("记忆持久化暂不可用",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.edit(1L, "测试", "")).getMessage());

   f.store.users.remove(1L);
   assertEquals("用户不存在或已失效",
           assertThrows(com.yansheng.aiknowledgebase.exception.BusinessException.class,
                   () -> f.service.edit(1L, "测试", "")).getMessage());
  }
 }

 @Test void parsedMemoryMapperEnforcesLikeEscapeAndNoUnsafeInterpolation() throws Exception {
  var configuration = new org.apache.ibatis.session.Configuration();
  try (var xml = org.apache.ibatis.io.Resources.getResourceAsStream("mapper/MemoryMapper.xml")) {
   new org.apache.ibatis.builder.xml.XMLMapperBuilder(xml, configuration, "mapper/MemoryMapper.xml",
           configuration.getSqlFragments()).parse();
  }
  String xmlSource = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/mapper/MemoryMapper.xml"));
  assertFalse(xmlSource.contains("${"), "MemoryMapper.xml must never use ${} interpolation");

  Map<String, Object> params = Map.of("userId", 1L, "includeDeleted", false, "query", "a\\%b", "limit", 10, "offset", 0L);
  String searchSql = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.MemoryMapper.pageSearch")
          .getBoundSql(params).getSql().replaceAll("\\s+", " ");
  assertTrue(searchSql.contains("LIKE CONCAT('%', ?, '%') ESCAPE '\\\\'"), searchSql);
  assertTrue(searchSql.contains("user_id=?"), searchSql);

  String updateSql = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.MemoryMapper.updateContent")
          .getBoundSql(Map.of("id", "id", "userId", 1L, "content", "c", "hash", "h"))
          .getSql().replaceAll("\\s+", " ");
  assertTrue(updateSql.contains("sync_state='PENDING'"), updateSql);
  assertTrue(updateSql.contains("claim_token=NULL"), updateSql);
  assertTrue(updateSql.contains("WHERE id=? AND user_id=? AND live_marker=1"), updateSql);
 }
}
