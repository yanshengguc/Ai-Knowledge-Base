package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.service.impl.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import java.net.URI;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** Real DDL/mapper/transactions, only the guarded runner's disposable instance; all providers are mocks. */
@Tag("integration")
class DurableMemoryMySqlIntegrationTest {
 static PooledDataSource source;static SqlSessionTemplate sql;
 MemoryMapper mapper;MemoryPersistence persistence;DataSourceTransactionManager manager;
 EmbeddingService embeddings;DurableMemoryVectorStore vectors;DurableMemoryService service;
 @BeforeAll static void database() throws Exception {
  assumeTrue(Boolean.getBoolean("aikb.memory.mysql.integration"),"Explicit disposable-memory-MySQL opt-in required");
  String url=System.getenv("AIKB_LEARNING_MYSQL_URL"),user=System.getenv("AIKB_LEARNING_MYSQL_USER"),password=System.getenv("AIKB_LEARNING_MYSQL_PASSWORD");
  assertNotNull(url);assertNotNull(user);assertNotNull(password);assertTrue(user.matches("aikb_it_[0-9a-f]{12}"));
  assertTrue(url.startsWith("jdbc:mysql://"));URI uri=URI.create(url.substring(5));
  assertTrue(List.of("127.0.0.1","localhost").contains(uri.getHost()));assertTrue(uri.getPort()>0&&uri.getPort()<=65535&&uri.getPort()!=3306);
  assertNull(uri.getUserInfo());assertNull(uri.getFragment());assertTrue(uri.getPath().matches("/aikb_learning_it_[0-9a-f]{12}"));
  if(uri.getRawQuery()!=null)for(String option:uri.getRawQuery().split("&"))assertTrue(List.of("useSSL=false","allowPublicKeyRetrieval=true","serverTimezone=UTC","characterEncoding=UTF-8").contains(option));
  source=new PooledDataSource("com.mysql.cj.jdbc.Driver",url,user,password);source.setDefaultAutoCommit(true);
  try(Connection c=source.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DATABASE()")){assertTrue(r.next());assertEquals(uri.getPath().substring(1),r.getString(1));}
  Configuration config=new Configuration();config.setMapUnderscoreToCamelCase(true);
  for(String name:List.of("Memory","Admin","User")){String path="mapper/"+name+"Mapper.xml";try(var xml=Resources.getResourceAsStream(path)){new XMLMapperBuilder(xml,config,path,config.getSqlFragments()).parse();}}
  config.setEnvironment(new Environment("isolated-durable-memory",new SpringManagedTransactionFactory(),source));sql=new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
 }
 @BeforeEach void fixture() throws Exception {
  execute("DROP TABLE IF EXISTS durable_memory");execute("DROP TABLE IF EXISTS knowledge_file");execute("DROP TABLE IF EXISTS knowledge");execute("DROP TABLE IF EXISTS `user`");
  execute("CREATE TABLE `user`(id BIGINT PRIMARY KEY,username VARCHAR(100),password VARCHAR(100),nickname VARCHAR(100),role VARCHAR(20)) ENGINE=InnoDB");
  execute("CREATE TABLE knowledge(id BIGINT PRIMARY KEY,user_id BIGINT) ENGINE=InnoDB");execute("CREATE TABLE knowledge_file(id BIGINT PRIMARY KEY,user_id BIGINT) ENGINE=InnoDB");
  execute("INSERT INTO `user` VALUES(1,'alice','unused','Alice','user'),(2,'bob','unused','Bob','user'),(9,'admin','unused','Admin','admin')");
  try(Connection c=source.getConnection()){ScriptUtils.executeSqlScript(c,new FileSystemResource("docs/migrations/20261030-durable-memory.sql"));}
  mapper=sql.getMapper(MemoryMapper.class);manager=new DataSourceTransactionManager(source);persistence=new MemoryPersistence(mapper,manager);
  embeddings=mock(EmbeddingService.class);vectors=mock(DurableMemoryVectorStore.class);when(embeddings.embed(anyString())).thenReturn(new float[]{1,0});
  service=new DurableMemoryService(persistence,vectors,embeddings,true,false,.92f,2,180,200,300);
 }
 @AfterEach void clear(){UserContext.remove();}
 @AfterAll static void close(){if(source!=null)source.forceCloseAll();}
 static void execute(String text)throws Exception{try(Connection c=source.getConnection();var s=c.createStatement()){s.execute(text);if(!c.getAutoCommit())c.commit();}}
 static String value(Connection c,String query)throws Exception{try(var s=c.createStatement();var r=s.executeQuery(query)){assertTrue(r.next());return r.getString(1);}}
 static String value(String query)throws Exception{try(Connection c=source.getConnection()){return value(c,query);}}
 String add(Long owner,String body){return persistence.accept(owner,body,200,false,0,0).id();}
 AdminServiceImpl admin(){var admin=new AdminServiceImpl("admin",sql.getMapper(AdminMapper.class),sql.getMapper(UserMapper.class));admin.setMemoryPersistence(persistence);UserEntity u=new UserEntity();u.setId(9L);u.setUsername("admin");UserContext.set(u);return admin;}
 void readyProvider(){when(vectors.ensureAvailable(anyBoolean())).thenReturn(true);when(vectors.upsert(any(),any())).thenReturn(true);when(vectors.delete(anyString())).thenReturn(true);}
 @Test void actualSchemaRejectsMissingAndWeakenedUniqueKey() throws Exception {
  assertTrue(persistence.available());assertEquals("0",value("SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='durable_memory' AND REFERENCED_TABLE_NAME IS NOT NULL"));
  execute("ALTER TABLE durable_memory DROP INDEX uk_durable_live,ADD UNIQUE KEY uk_durable_live(user_id,content_hash,live_marker,id)");assertFalse(persistence.available());assertThrows(BusinessException.class,()->service.accept(1L,"never accepted"));verifyNoInteractions(vectors,embeddings);
  execute("DROP TABLE durable_memory");assertFalse(persistence.available());assertThrows(BusinessException.class,()->service.accept(1L,"missing table"));
  assertDoesNotThrow(()->admin().deleteUser(2L));assertFalse(mapper.userExists(2L));
 }
 @Test void acceptsAreCommittedBeforeEmbeddingAndAllProviderCallsAreOutsideTransactions() throws Exception {
  readyProvider();try(Connection observer=source.getConnection()){
   when(embeddings.embed("body first")).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals("body first",value(observer,"SELECT content FROM durable_memory WHERE user_id=1"));assertEquals("PENDING",value(observer,"SELECT sync_state FROM durable_memory WHERE user_id=1"));assertNotNull(value(observer,"SELECT claim_token FROM durable_memory WHERE user_id=1"));return new float[]{1,0};});
   when(vectors.upsert(any(),any())).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals("body first",value(observer,"SELECT content FROM durable_memory WHERE user_id=1"));return true;});
   var accepted=service.accept(1L,"body first");assertEquals("READY",mapper.selectAny(accepted.id()).getSyncState());
   when(vectors.delete(accepted.id())).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertNull(value(observer,"SELECT content FROM durable_memory WHERE user_id=1"));assertEquals("DELETE_PENDING",value(observer,"SELECT sync_state FROM durable_memory WHERE user_id=1"));return true;});
   service.delete(1L,accepted.id());assertEquals("DELETED",mapper.selectAny(accepted.id()).getSyncState());assertNull(mapper.selectAny(accepted.id()).getContent());
  }
 }
 @Test void twoConnectionsDeduplicateExactlyAndCapacityIncludesPendingUnderConcurrency() throws Exception {
  ExecutorService pool=Executors.newFixedThreadPool(2);try{
   CyclicBarrier start=new CyclicBarrier(2);Callable<MemoryPersistence.Acceptance> call=()->{start.await(5,TimeUnit.SECONDS);return persistence.accept(1L,"  exact\n正文  ",200,true,1,0);};
   var a=pool.submit(call);var b=pool.submit(call);var x=a.get(10,TimeUnit.SECONDS);var y=b.get(10,TimeUnit.SECONDS);assertEquals(x.id(),y.id());assertNotEquals(x.created(),y.created());assertEquals(1,mapper.countLive(1L));assertEquals("  exact\n正文  ",mapper.selectAny(x.id()).getContent());
   String other=add(2L,"  exact\n正文  ");assertNotEquals(other,x.id());
   CyclicBarrier capacityStart=new CyclicBarrier(2);Callable<String> first=()->{capacityStart.await(5,TimeUnit.SECONDS);return persistence.accept(1L,"new-A",200,true,1,0).id();};Callable<String> second=()->{capacityStart.await(5,TimeUnit.SECONDS);return persistence.accept(1L,"new-B",200,true,1,0).id();};
   var p=pool.submit(first);var q=pool.submit(second);p.get(10,TimeUnit.SECONDS);q.get(10,TimeUnit.SECONDS);assertEquals(1,mapper.countLive(1L));assertEquals("3",value("SELECT COUNT(*) FROM durable_memory WHERE user_id=1"));assertNull(mapper.selectAny(x.id()).getContent());assertEquals("CAPACITY",mapper.selectAny(x.id()).getDeletedReason());
   verifyNoInteractions(vectors,embeddings);
  }finally{pool.shutdownNow();}
 }
 @Test void insertFailureRollsBackEvictionAndDeletedBodiesDoNotBlockNewExactText() throws Exception {
  String original=add(1L,"retained");MemoryMapper failing=mock(MemoryMapper.class,org.mockito.AdditionalAnswers.delegatesTo(mapper));doThrow(new IllegalStateException("controlled insert failure")).when(failing).insert(any(),anyInt());
  var p=new MemoryPersistence(failing,manager);assertThrows(IllegalStateException.class,()->p.accept(1L,"fails",200,true,1,0));assertEquals("retained",mapper.selectAny(original).getContent());assertEquals(1,mapper.countLive(1L));
  execute("UPDATE durable_memory SET last_error='legacy sensitive text' WHERE id='"+original+"'");persistence.delete(1L,original);assertNull(mapper.selectAny(original).getLastError());String next=add(1L,"retained");assertNotEquals(next,original);assertEquals(1,mapper.countLive(1L));assertNull(mapper.selectAny(original).getContent());
 }
 @Test void twoClaimsOnlyOneWinsAndReconstructedServiceRecoversExpiredLease() throws Exception {
  String id=add(1L,"recover me"),other=add(1L,"waiting");ExecutorService pool=Executors.newFixedThreadPool(2);try{
   CyclicBarrier start=new CyclicBarrier(2);Callable<MemoryEntity> claim=()->{start.await(5,TimeUnit.SECONDS);return persistence.claim(id,1L,300,true,false);};var a=pool.submit(claim);var b=pool.submit(claim);MemoryEntity x=a.get(10,TimeUnit.SECONDS),y=b.get(10,TimeUnit.SECONDS);MemoryEntity old=x!=null?x:y;assertNotNull(old);assertTrue(x==null||y==null);assertNull(persistence.claim(other,1L,300,true,false));
   execute("UPDATE durable_memory SET claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+id+"'");
   MemoryPersistence rebuilt=new MemoryPersistence(mapper,manager);MemoryEntity newer=rebuilt.claim(id,1L,300,true,false);assertNotNull(newer);assertNotEquals(old.getClaimToken(),newer.getClaimToken());assertFalse(persistence.finishIndex(old));assertEquals(newer.getClaimToken(),mapper.selectAny(id).getClaimToken());assertTrue(rebuilt.finishIndex(newer));
   readyProvider();clearInvocations(embeddings);assertEquals(1,service.retry(1L,1).ready());verify(embeddings).embed("waiting");
   assertEquals("READY",mapper.selectAny(id).getSyncState());
  }finally{pool.shutdownNow();}
 }
 @Test void adminDeleteRollsBackOriginalGuardsAndCleansWithModeOffThroughSpringWiring() throws Exception {
  String id=add(2L,"private");execute("INSERT INTO knowledge VALUES(5,2)");AdminServiceImpl admin=admin();assertThrows(BusinessException.class,()->admin.deleteUser(2L));assertEquals("private",mapper.selectAny(id).getContent());assertTrue(mapper.userExists(2L));execute("DELETE FROM knowledge");
  try(var context=new AnnotationConfigApplicationContext()){
   var properties=context.getEnvironment().getPropertySources();properties.remove("systemEnvironment");properties.remove("systemProperties");properties.addFirst(new MapPropertySource("isolated",Map.of("memory.persistence.enabled","false","admin.usernames","admin")));
   context.registerBean(MemoryPersistence.class,()->persistence);context.registerBean(AdminMapper.class,()->sql.getMapper(AdminMapper.class));context.registerBean(UserMapper.class,()->sql.getMapper(UserMapper.class));context.registerBean(AdminServiceImpl.class);context.refresh();context.getBean(AdminServiceImpl.class).deleteUser(2L);
  }
  assertFalse(mapper.userExists(2L));MemoryEntity tomb=mapper.selectAny(id);assertNull(tomb.getContent());assertEquals("USER_DELETED",tomb.getDeletedReason());assertEquals("DELETE_PENDING",tomb.getSyncState());verifyNoInteractions(vectors,embeddings);
 }
 @Test void userDeleteAndAcceptSerializeAndDeletedOwnerCannotReachProviders() throws Exception {
  String id=add(2L,"old");CountDownLatch locked=new CountDownLatch(1),release=new CountDownLatch(1),acceptStarted=new CountDownLatch(1);ExecutorService pool=Executors.newFixedThreadPool(2);
  try{
   var deletion=pool.submit(()->persistence.deleteUser(2L,()->{locked.countDown();try{assertTrue(release.await(5,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}return sql.getMapper(AdminMapper.class).deleteUser(2L);}));assertTrue(locked.await(5,TimeUnit.SECONDS));
   var accepting=pool.submit(()->{acceptStarted.countDown();return assertThrows(BusinessException.class,()->service.accept(2L,"too late"));});assertTrue(acceptStarted.await(5,TimeUnit.SECONDS));assertFalse(accepting.isDone());release.countDown();deletion.get(10,TimeUnit.SECONDS);accepting.get(10,TimeUnit.SECONDS);
   assertNull(mapper.selectAny(id).getContent());assertEquals(0,mapper.countLive(2L));assertThrows(BusinessException.class,()->service.retry(2L,10));assertTrue(service.recall(2L,"query",3).isEmpty());verifyNoInteractions(vectors,embeddings);
  }finally{release.countDown();pool.shutdownNow();}
 }
 @Test void deletionEvictionAndTtlFenceLateWritesIncludingUnknownResultAfterConfirmedDeletion() throws Exception {
  readyProvider();List<String> ids=new ArrayList<>();
  when(vectors.upsert(any(),any())).thenAnswer(c->{MemoryEntity claim=c.getArgument(0);ids.add(claim.getId());execute("UPDATE durable_memory SET claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+claim.getId()+"'");service.delete(1L,claim.getId());assertEquals("DELETED",mapper.selectAny(claim.getId()).getSyncState());throw new IllegalStateException("unknown after remote body-secret must not persist");});
  String unknown=service.accept(1L,"unknown remote result").id();assertEquals("DELETE_PENDING",mapper.selectAny(unknown).getSyncState());assertNull(mapper.selectAny(unknown).getContent());assertFalse(mapper.selectAny(unknown).getLastError().contains("body-secret"));assertNull(mapper.selectAny(unknown).getClaimToken());
  doAnswer(c->{MemoryEntity claim=c.getArgument(0);persistence.accept(1L,"newer capacity",200,true,1,0);return true;}).when(vectors).upsert(any(),any());String evicted=service.accept(1L,"evicted in flight").id();assertNull(mapper.selectAny(evicted).getContent());assertEquals("CAPACITY",mapper.selectAny(evicted).getDeletedReason());assertEquals("DELETE_PENDING",mapper.selectAny(evicted).getSyncState());
  // The next raw accept avoids provider work and removes the unrelated live capacity row first.
  persistence.delete(1L,mapper.oldest(1L,1).get(0).getId());
  doAnswer(c->{MemoryEntity claim=c.getArgument(0);execute("UPDATE durable_memory SET expires_at=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+claim.getId()+"'");assertTrue(service.recall(1L,"expired",3).isEmpty());return true;}).when(vectors).upsert(any(),any());String expired=service.accept(1L,"expires during write").id();assertEquals("TTL",mapper.selectAny(expired).getDeletedReason());assertNull(mapper.selectAny(expired).getContent());assertEquals("DELETE_PENDING",mapper.selectAny(expired).getSyncState());
 }
 @Test void orphanTombstonesRemainDeletableAndConfirmedDeletedRowsCanBeRechecked() throws Exception {
  String id=add(2L,"orphan body");admin().deleteUser(2L);readyProvider();assertEquals(1,service.retryDeletions(9L,1).deleted());assertEquals("DELETED",mapper.selectAny(id).getSyncState());assertNull(mapper.selectAny(id).getContent());
  assertEquals(1,service.retryDeletions(9L,1).deleted());verify(vectors,times(2)).delete(id);verifyNoInteractions(embeddings);
  assertThrows(BusinessException.class,()->service.retryDeletions(2L,1));
 }
 @Test void sameOwnerAdminCleanupWaitsForUserLockThenSeesCommittedClaim() throws Exception {
  String pending=add(1L,"claimed"),deleted=add(1L,"tomb");persistence.delete(1L,deleted);
  CountDownLatch normalHasUserLock=new CountDownLatch(1),cleanupReachedLock=new CountDownLatch(1),release=new CountDownLatch(1);
  MemoryMapper delayed=mock(MemoryMapper.class,org.mockito.AdditionalAnswers.delegatesTo(mapper));
  doAnswer(c->{normalHasUserLock.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));return mapper.claim(c.getArgument(0),c.getArgument(1),c.getArgument(2),c.getArgument(3),c.getArgument(4));}).when(delayed).claim(eq(pending),eq(1L),anyString(),anyInt(),anyBoolean());
  MemoryMapper observed=mock(MemoryMapper.class,org.mockito.AdditionalAnswers.delegatesTo(mapper));
  doAnswer(c->{cleanupReachedLock.countDown();return mapper.lockUser(1L);}).when(observed).lockUser(1L);
  MemoryPersistence normal=new MemoryPersistence(delayed,manager),cleanup=new MemoryPersistence(observed,manager);ExecutorService pool=Executors.newFixedThreadPool(2);
  try {
   var first=pool.submit(()->normal.claim(pending,1L,300,true,false));assertTrue(normalHasUserLock.await(5,TimeUnit.SECONDS));
   var second=pool.submit(()->cleanup.claim(deleted,1L,300,true,true));assertTrue(cleanupReachedLock.await(5,TimeUnit.SECONDS));
   // If an ordinary existence read happened before this blocked lock, RR would retain an old snapshot.
   release.countDown();assertNotNull(first.get(10,TimeUnit.SECONDS));assertNull(second.get(10,TimeUnit.SECONDS));assertNull(mapper.selectAny(deleted).getClaimToken());
  }finally{release.countDown();pool.shutdownNow();}
 }
 @Test void fairnessReadyIdempotenceAndDatabaseVisibilityHoldAcrossRealRows() throws Exception {
  String tomb=add(1L,"delete"),pending=add(1L,"pending"),foreign=add(2L,"foreign");persistence.delete(1L,tomb);execute("UPDATE durable_memory SET updated_at=TIMESTAMPADD(SECOND,-10,CURRENT_TIMESTAMP(6)) WHERE id='"+tomb+"'");readyProvider();when(vectors.delete(tomb)).thenReturn(false);
  assertEquals(1,service.retry(1L,1).pending());verifyNoInteractions(embeddings);assertEquals(1,service.retry(1L,1).ready());assertEquals("READY",mapper.selectAny(pending).getSyncState());
  when(vectors.query(eq(1L),any(),anyInt())).thenReturn(List.of(new DurableMemoryVectorStore.Hit(foreign,0),new DurableMemoryVectorStore.Hit(tomb,0),new DurableMemoryVectorStore.Hit("unknown",0),new DurableMemoryVectorStore.Hit(pending,0)));
  assertEquals(List.of("pending"),service.recall(1L,"query",5));clearInvocations(embeddings);service.retry(1L,20);verifyNoInteractions(embeddings);
  execute("UPDATE durable_memory SET expires_at=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+pending+"'");assertTrue(service.recall(1L,"query",5).isEmpty());assertTrue(service.list(1L,1,100,false).list().isEmpty());assertTrue(service.list(1L,1,100,true).list().stream().allMatch(r->r.content()==null));
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void oldEmptyFetchCannotOverwriteLateIndexCompletionOrUnknownWrite(boolean successfulWrite) throws Exception {
  readyProvider();Set<String> remote=ConcurrentHashMap.newKeySet();AtomicReference<MemoryEntity> indexing=new AtomicReference<>();
  CountDownLatch upsertStarted=new CountDownLatch(1),allowWrite=new CountDownLatch(1),emptyFetched=new CountDownLatch(1),allowDeleteFinish=new CountDownLatch(1);ExecutorService pool=Executors.newFixedThreadPool(2);
  when(vectors.upsert(any(),any())).thenAnswer(c->{MemoryEntity old=c.getArgument(0);indexing.set(old);upsertStarted.countDown();assertTrue(allowWrite.await(5,TimeUnit.SECONDS));remote.add(old.getId());if(!successfulWrite)throw new IllegalStateException("controlled unknown upsert");return true;});
  when(vectors.delete(anyString())).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());remote.remove(c.getArgument(0));assertTrue(remote.isEmpty());emptyFetched.countDown();assertTrue(allowDeleteFinish.await(5,TimeUnit.SECONDS));return true;});
  try {
   var accepting=pool.submit(()->service.accept(1L,"in-flight body"));assertTrue(upsertStarted.await(5,TimeUnit.SECONDS));String id=indexing.get().getId();execute("UPDATE durable_memory SET claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+id+"'");
   var deleting=pool.submit(()->service.delete(1L,id));assertTrue(emptyFetched.await(5,TimeUnit.SECONDS));String deletionToken=mapper.selectAny(id).getClaimToken();assertNotNull(deletionToken);assertNotEquals(indexing.get().getClaimToken(),deletionToken);
   allowWrite.countDown();assertEquals(id,accepting.get(10,TimeUnit.SECONDS).id());assertEquals(deletionToken,mapper.selectAny(id).getClaimToken());assertEquals("DELETE_PENDING",mapper.selectAny(id).getSyncState());assertNull(mapper.selectAny(id).getContent());assertTrue(remote.contains(id));
   allowDeleteFinish.countDown();assertEquals("DELETE_PENDING",deleting.get(10,TimeUnit.SECONDS).state());assertEquals("DELETE_PENDING",mapper.selectAny(id).getSyncState());assertNull(mapper.selectAny(id).getClaimToken());assertTrue(remote.contains(id));
   when(vectors.query(eq(1L),any(),anyInt())).thenReturn(List.of(new DurableMemoryVectorStore.Hit(id,0)));assertTrue(service.recall(1L,"query",3).isEmpty());
   doAnswer(c->{remote.remove(c.getArgument(0));return true;}).when(vectors).delete(anyString());assertEquals(1,service.retry(1L,1).deleted());assertTrue(remote.isEmpty());assertEquals("DELETED",mapper.selectAny(id).getSyncState());
  }finally{allowWrite.countDown();allowDeleteFinish.countDown();pool.shutdownNow();}
 }
 @Test void lateMarkersAdvancePastIdenticalFutureTimestampAndPreserveDeletionToken() throws Exception {
  String id=add(1L,"body");MemoryEntity old=persistence.claim(id,1L,300,true,false);execute("UPDATE durable_memory SET claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id='"+id+"'");persistence.delete(1L,id);MemoryEntity deleting=persistence.claim(id,1L,300,true,false);
  execute("UPDATE durable_memory SET updated_at='2099-01-01 00:00:00.123456' WHERE id='"+id+"'");LocalDateTime initial=mapper.selectAny(id).getUpdatedAt();
  assertFalse(persistence.finishIndex(old));MemoryEntity first=mapper.selectAny(id);assertEquals(initial.plusNanos(1000),first.getUpdatedAt(),"DB clock before stored version must still advance by one microsecond");assertEquals(deleting.getClaimToken(),first.getClaimToken());
  persistence.fail(old,"索引结果未知，待显式补偿");MemoryEntity second=mapper.selectAny(id);assertEquals(first.getUpdatedAt().plusNanos(1000),second.getUpdatedAt());assertEquals(deleting.getClaimToken(),second.getClaimToken());assertFalse(persistence.finishDelete(deleting));assertEquals("DELETE_PENDING",mapper.selectAny(id).getSyncState());
  readyProvider();assertEquals(1,service.retry(1L,1).deleted());assertEquals("DELETED",mapper.selectAny(id).getSyncState());
 }
 @ParameterizedTest @ValueSource(strings={"PRIMARY","uk_durable_live"})
 void prefixPrimaryOrLiveHashUniqueKeyIsUnavailableAndCannotAccept(String index) throws Exception {
  if(index.equals("PRIMARY"))execute("ALTER TABLE durable_memory DROP PRIMARY KEY,ADD PRIMARY KEY(id(1))");
  else execute("ALTER TABLE durable_memory DROP INDEX uk_durable_live,ADD UNIQUE KEY uk_durable_live(user_id,content_hash(1),live_marker)");
  assertEquals("1",value("SELECT SUB_PART FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='durable_memory' AND INDEX_NAME='"+index+"' AND COLUMN_NAME='"+(index.equals("PRIMARY")?"id":"content_hash")+"'"));
  assertFalse(mapper.schemaAvailable(),"a legal prefix key must not be treated as full-column uniqueness");assertFalse(persistence.available());assertThrows(BusinessException.class,()->service.accept(1L,"foo"));assertEquals("0",value("SELECT COUNT(*) FROM durable_memory"));verifyNoInteractions(vectors,embeddings);
  if(index.equals("PRIMARY"))execute("ALTER TABLE durable_memory DROP PRIMARY KEY,ADD PRIMARY KEY(id)");
  else execute("ALTER TABLE durable_memory DROP INDEX uk_durable_live,ADD UNIQUE KEY uk_durable_live(user_id,content_hash,live_marker)");
  assertTrue(mapper.schemaAvailable());assertTrue(persistence.available());assertNotNull(service.accept(1L,"hello").id());
 }
}
