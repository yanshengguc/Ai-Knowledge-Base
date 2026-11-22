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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import java.net.URI;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** Only the guarded runner's disposable loopback instance; never Boot/application configuration/real providers. */
@Tag("integration")
class FileIndexRetryMySqlIntegrationTest {
    private static PooledDataSource source;
    private static SqlSessionTemplate sql;
    private FileMapper files; private ChunkMapper chunks; private FileOperationClaims claims;
    private AnnotationConfigApplicationContext recoveryContext;
    @BeforeAll static void database() throws Exception {
        assumeTrue(Boolean.getBoolean("aikb.file.retry.mysql.integration"),"Explicit disposable-file-MySQL opt-in required");
        String url=System.getenv("AIKB_LEARNING_MYSQL_URL"),user=System.getenv("AIKB_LEARNING_MYSQL_USER"),password=System.getenv("AIKB_LEARNING_MYSQL_PASSWORD");
        assertNotNull(url);assertNotNull(user);assertNotNull(password);assertTrue(user.matches("aikb_it_[0-9a-f]{12}"));
        assertTrue(url.startsWith("jdbc:mysql://"));URI uri=URI.create(url.substring(5));
        assertTrue(List.of("127.0.0.1","localhost").contains(uri.getHost()));assertTrue(uri.getPort()>0&&uri.getPort()<=65535&&uri.getPort()!=3306);
        assertNull(uri.getUserInfo());assertNull(uri.getFragment());assertTrue(uri.getPath().matches("/aikb_learning_it_[0-9a-f]{12}"));
        if(uri.getRawQuery()!=null)for(String option:uri.getRawQuery().split("&"))assertTrue(List.of("useSSL=false","allowPublicKeyRetrieval=true","serverTimezone=UTC","characterEncoding=UTF-8").contains(option));
        source=new PooledDataSource("com.mysql.cj.jdbc.Driver",url,user,password);source.setDefaultAutoCommit(true);
        try(Connection c=source.getConnection();var s=c.createStatement();var result=s.executeQuery("SELECT DATABASE()")){assertTrue(result.next());assertEquals(uri.getPath().substring(1),result.getString(1));}
        Configuration config=new Configuration();config.setMapUnderscoreToCamelCase(true);
        for(String name:List.of("File","Chunk")){String path="mapper/"+name+"Mapper.xml";try(var xml=Resources.getResourceAsStream(path)){new XMLMapperBuilder(xml,config,path,config.getSqlFragments()).parse();}}
        config.setEnvironment(new Environment("isolated-file-retry",new SpringManagedTransactionFactory(),source));
        sql=new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
    }
    @BeforeEach void fixtures() throws Exception {
        execute("DROP TABLE IF EXISTS knowledge_chunk");execute("DROP TABLE IF EXISTS knowledge_file");execute("DROP TABLE IF EXISTS knowledge");execute("DROP TABLE IF EXISTS `user`");
        execute("CREATE TABLE `user`(id BIGINT PRIMARY KEY,username VARCHAR(100)) ENGINE=InnoDB");
        execute("CREATE TABLE knowledge(id BIGINT PRIMARY KEY,user_id BIGINT,author VARCHAR(100)) ENGINE=InnoDB");
        execute("INSERT INTO `user` VALUES(101,'owner'),(102,'other')");execute("INSERT INTO knowledge VALUES(201,101,'owner')");
        execute("CREATE TABLE knowledge_file(id BIGINT PRIMARY KEY,user_id BIGINT,knowledge_id BIGINT,file_name VARCHAR(255),file_type VARCHAR(255),file_size BIGINT,file_url VARCHAR(500),status VARCHAR(20),error_msg VARCHAR(500),create_time DATETIME,update_time DATETIME) ENGINE=InnoDB");
        execute("CREATE TABLE knowledge_chunk(id BIGINT PRIMARY KEY,file_id BIGINT,chunk_index INT,content TEXT,content_length INT,create_time DATETIME,update_time DATETIME) ENGINE=InnoDB");
        execute("INSERT INTO knowledge_file(id,user_id,knowledge_id,file_name,status,error_msg) VALUES(301,101,201,'a.md','FAILED','original failure'),(302,101,201,'b.md','SUCCESS',NULL)");
        execute("INSERT INTO knowledge_chunk(id,file_id,chunk_index,content,content_length) VALUES(401,301,0,'original chunk',14),(402,302,0,'other chunk',11)");
        files=sql.getMapper(FileMapper.class);chunks=sql.getMapper(ChunkMapper.class);claims=new FileOperationClaims(files,new DataSourceTransactionManager(source));
        UserEntity u=new UserEntity();u.setId(101L);u.setUsername("owner");UserContext.set(u);
    }
    @AfterEach void clear(){UserContext.remove();if(recoveryContext!=null)recoveryContext.close();}
    @AfterAll static void close(){if(source!=null)source.forceCloseAll();}
    static void execute(String statement)throws Exception{try(Connection c=source.getConnection();var s=c.createStatement()){s.execute(statement);if(!c.getAutoCommit())c.commit();}}
    void migrate()throws Exception{execute(Files.readString(Path.of("docs/migrations/20261030-file-index-retry.sql")));files.updateStatusWithStage(301L,"FAILED","original failure","INDEX");}
    KnowledgeMapper knowledge(){KnowledgeMapper mapper=mock(KnowledgeMapper.class);KnowledgeEntity k=new KnowledgeEntity();k.setId(201L);k.setUserId(101L);k.setAuthor("owner");when(mapper.selectById(201L)).thenReturn(k);return mapper;}
    FileServiceImpl service(FileMapper mapper,VectorStoreService vectors,java.util.concurrent.Executor executor){var s=new FileServiceImpl(mock(DocumentService.class),mock(OssService.class),knowledge(),mapper,chunks,executor,mock(RetrievalService.class),vectors);s.setFileOperations(claims);return s;}
    @Test void unmigratedReadsAndLegacyFailuresWorkThenMigrationDoesNotInventHistoricalEligibility()throws Exception{
        assertEquals(0,files.hasFailureStageColumn());assertEquals(2,files.selectFileByKnowledgeId(201L).size());assertEquals("original failure",files.selectById(301L).getErrorMsg());
        claims.updateStatus(301L,"FAILED","new legacy failure","INDEX");assertEquals("new legacy failure",files.selectById(301L).getErrorMsg());assertThrows(BusinessException.class,()->claims.claimRetry(301L,201L));
        execute(Files.readString(Path.of("docs/migrations/20261030-file-index-retry.sql")));assertEquals(1,files.hasFailureStageColumn());assertNull(files.selectFailureStages(List.of(301L)).get(0).getFailureStage());assertThrows(BusinessException.class,()->claims.claimRetry(301L,201L));
    }
    @Test void twoIndependentConnectionsCanReserveOnlyOneRetry()throws Exception{
        migrate();CyclicBarrier start=new CyclicBarrier(2);ExecutorService pool=Executors.newFixedThreadPool(2);
        List<Runnable> queued=new CopyOnWriteArrayList<>();VectorStoreService vectors=mock(VectorStoreService.class);EmbeddingService embeddings=mock(EmbeddingService.class);
        when(embeddings.embedBatch(anyList())).thenReturn(List.of(new float[]{1f}));when(vectors.countExisting(List.of(401L))).thenReturn(1);
        var service=service(files,vectors,queued::add);service.setIndexingService(new IndexingServiceImpl(embeddings,vectors,chunks,20));
        try{Callable<Boolean> attempt=()->{UserEntity u=new UserEntity();u.setId(101L);u.setUsername("owner");UserContext.set(u);try{start.await(5,TimeUnit.SECONDS);try{return "PROCESSING".equals(service.retryIndex(301L).getStatus());}catch(BusinessException rejected){return false;}}finally{UserContext.remove();}};
            var a=pool.submit(attempt);var b=pool.submit(attempt);assertEquals(1,(a.get(5,TimeUnit.SECONDS)?1:0)+(b.get(5,TimeUnit.SECONDS)?1:0));assertEquals(1,queued.size());assertEquals("PROCESSING",files.selectById(301L).getStatus());verifyNoInteractions(embeddings,vectors);
            queued.remove(0).run();assertEquals("SUCCESS",files.selectById(301L).getStatus());verify(embeddings,times(1)).embedBatch(List.of("original chunk"));
            assertThrows(BusinessException.class,()->claims.finishRetry(301L,201L,"FAILED","late"));assertEquals("SUCCESS",files.selectById(301L).getStatus());
        }finally{pool.shutdownNow();}
    }
    @Test void busyLaterTargetRollsBackEarlierClaimAndForeignKnowledgeCannotClaim()throws Exception{
        migrate();files.updateStatusWithStage(302L,"PROCESSING","busy","INDEX");
        assertThrows(BusinessException.class,()->claims.claimCleanup(List.of(302L,301L),201L));
        assertEquals("FAILED",files.selectById(301L).getStatus());assertEquals("original failure",files.selectById(301L).getErrorMsg());assertEquals("INDEX",files.selectFailureStages(List.of(301L)).get(0).getFailureStage());
        assertThrows(BusinessException.class,()->claims.claimCleanup(List.of(301L),999L));assertEquals("FAILED",files.selectById(301L).getStatus());
    }
    @Test void actualRetryIndexesOriginalChunksOutsideTransactionAfterCommittedClaim()throws Exception{
        migrate();List<Runnable> queue=new ArrayList<>();VectorStoreService vectors=mock(VectorStoreService.class);EmbeddingService embedding=mock(EmbeddingService.class);
        when(embedding.embedBatch(anyList())).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals("PROCESSING",files.selectById(301L).getStatus());assertEquals(List.of("original chunk"),c.getArgument(0));return List.of(new float[]{1f});});when(vectors.countExisting(List.of(401L))).thenReturn(1);
        var s=service(files,vectors,queue::add);s.setIndexingService(new IndexingServiceImpl(embedding,vectors,chunks,20));
        assertEquals("PROCESSING",s.retryIndex(301L).getStatus());assertEquals(1,queue.size());queue.remove(0).run();assertEquals("SUCCESS",files.selectById(301L).getStatus());assertNull(files.selectFailureStages(List.of(301L)).get(0).getFailureStage());
        assertEquals(401L,chunks.selectByFileId(301L).get(0).getId());assertEquals("original chunk",chunks.selectByFileId(301L).get(0).getContent());clearInvocations(embedding,vectors);s.retryIndex(301L);verifyNoInteractions(embedding,vectors);
    }
    @Test void staleDeleteCannotBypassRetryAndInverseClaimBlocksRetry()throws Exception{
        migrate();FileEntity stale=files.selectById(301L);claims.claimRetry(301L,201L);
        FileMapper staleRead=mock(FileMapper.class,org.mockito.AdditionalAnswers.delegatesTo(files));doReturn(stale).when(staleRead).selectById(301L);
        VectorStoreService vectors=mock(VectorStoreService.class);var s=service(staleRead,vectors,Runnable::run);
        assertThrows(BusinessException.class,()->s.deleteFile(301L));verifyNoInteractions(vectors);assertEquals(1,chunks.selectByFileId(301L).size());
        claims.finishRetry(301L,201L,"FAILED","new retry failure");var deletion=claims.claimCleanup(List.of(301L),201L);
        var retry=service(files,vectors,Runnable::run);retry.setIndexingService(mock(IndexingService.class));assertThrows(BusinessException.class,()->retry.retryIndex(301L));claims.restore(deletion);assertEquals("new retry failure",files.selectById(301L).getErrorMsg());
    }
    @Test void realKnowledgeEntryRestoresAllFreshFailureSnapshotsAfterExternalPartialCleanup()throws Exception{
        migrate();files.updateStatusWithStage(301L,"FAILED","newest retry failure","INDEX");files.updateStatusWithStage(302L,"FAILED","unknown failure","UNKNOWN");
        VectorStoreService vectors=mock(VectorStoreService.class);
        doAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals("PROCESSING",files.selectById(301L).getStatus());assertEquals("PROCESSING",files.selectById(302L).getStatus());if(c.<Long>getArgument(0)==302L)throw new IllegalStateException("controlled external failure");return null;}).when(vectors).deleteByFileId(anyLong());
        var k=new KnowledgeServiceImpl(knowledge(),files,chunks,vectors,mock(DocumentService.class),mock(org.springframework.data.redis.core.RedisTemplate.class));k.setFileOperations(claims);
        assertThrows(BusinessException.class,()->k.deleteKnowledge(201L));assertEquals(2,files.selectFileByKnowledgeId(201L).size());assertEquals("FAILED",files.selectById(301L).getStatus());assertEquals("newest retry failure",files.selectById(301L).getErrorMsg());assertEquals("unknown failure",files.selectById(302L).getErrorMsg());
        assertEquals("INDEX",files.selectFailureStages(List.of(301L)).get(0).getFailureStage());assertEquals("UNKNOWN",files.selectFailureStages(List.of(302L)).get(0).getFailureStage());assertEquals(1,chunks.selectByFileId(301L).size());assertEquals(1,chunks.selectByFileId(302L).size());
    }
    void recovery() throws Exception {
        migrate();execute(Files.readString(Path.of("docs/migrations/20261030-file-index-recovery.sql")));
        rebuildClaims();
    }
    void rebuildClaims() {
        if(recoveryContext!=null)recoveryContext.close();recoveryContext=new AnnotationConfigApplicationContext();
        var props=recoveryContext.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));
        recoveryContext.registerBean(FileMapper.class,()->files);recoveryContext.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->new DataSourceTransactionManager(source));recoveryContext.registerBean(FileOperationClaims.class);recoveryContext.refresh();claims=recoveryContext.getBean(FileOperationClaims.class);
    }
    static String value(Connection c,String text) throws Exception {try(var s=c.createStatement();var r=s.executeQuery(text)){assertTrue(r.next());return r.getString(1);}}
    static String value(String text) throws Exception {try(Connection c=source.getConnection()){return value(c,text);}}
    static void actor(){UserEntity u=new UserEntity();u.setId(101L);u.setUsername("owner");UserContext.set(u);}
    FileServiceImpl recovered(VectorStoreService vectors,EmbeddingService embedding,java.util.concurrent.Executor executor){var s=service(files,vectors,executor);s.setIndexingService(new IndexingServiceImpl(embedding,vectors,chunks,1));return s;}
    void expire(Long id) throws Exception {execute("UPDATE knowledge_file SET claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id="+id);}

    @Test void actualRecoveryMigrationKeepsHistoricalNullsAndOldReadsWhenDisabledOrMissing() throws Exception {
        migrate();assertFalse(files.hasRetryRecoveryColumns());List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);rebuildClaims();var enabled=recovered(vectors,embed,queue::add);
        assertThrows(BusinessException.class,()->enabled.retryIndex(301L));assertEquals(2,enabled.listByKnowledgeId(201L).size());assertTrue(queue.isEmpty());
        execute(Files.readString(Path.of("docs/migrations/20261030-file-index-recovery.sql")));assertTrue(files.hasRetryRecoveryColumns());FileEntity historical=files.selectForUpdate(301L);assertNull(historical.getOperationKind());assertNull(historical.getClaimToken());assertNull(historical.getClaimUntil());
        var off=new FileOperationClaims(files,new DataSourceTransactionManager(source));claims=off;var legacy=recovered(vectors,embed,queue::add);legacy.retryIndex(301L);assertEquals(1,queue.size());assertNull(files.selectForUpdate(301L).getOperationKind());rebuildClaims();var on=recovered(vectors,embed,queue::add);assertThrows(BusinessException.class,()->on.retryIndex(301L));assertEquals(1,queue.size());verifyNoInteractions(vectors,embed);
    }
    @ParameterizedTest @ValueSource(strings={"token-case","token-charset","token-type","lease-precision","lease-type","kind-length","kind-nullable","stage-type"})
    void incompatibleRecoveryColumnsFailClosedWithoutBreakingBaseLists(String mode) throws Exception {
        recovery();switch(mode){
            case "token-case"->execute("ALTER TABLE knowledge_file MODIFY claim_token CHAR(36) CHARACTER SET ascii COLLATE ascii_general_ci NULL");
            case "token-charset"->execute("ALTER TABLE knowledge_file MODIFY claim_token CHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL");
            case "token-type"->execute("ALTER TABLE knowledge_file MODIFY claim_token VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL");
            case "lease-precision"->execute("ALTER TABLE knowledge_file MODIFY claim_until DATETIME NULL");
            case "lease-type"->execute("ALTER TABLE knowledge_file MODIFY claim_until TIMESTAMP(6) NULL");
            case "kind-length"->execute("ALTER TABLE knowledge_file MODIFY operation_kind VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NULL");
            case "kind-nullable"->{execute("UPDATE knowledge_file SET operation_kind='' ");execute("ALTER TABLE knowledge_file MODIFY operation_kind VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL");}
            case "stage-type"->execute("ALTER TABLE knowledge_file MODIFY failure_stage TEXT NULL");
        }
        assertFalse(files.hasRetryRecoveryColumns());List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var service=recovered(vectors,embed,queue::add);assertEquals(2,service.listByKnowledgeId(201L).size());assertThrows(BusinessException.class,()->service.retryIndex(301L));assertTrue(queue.isEmpty());assertEquals("FAILED",files.selectById(301L).getStatus());verifyNoInteractions(vectors,embed);
    }
    @Test void twoConnectionsTakeOverOnlyOneExpiredTaskAndOldQueuedWorkerDoesNothing() throws Exception {
        recovery();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);when(embed.embedBatch(anyList())).thenReturn(List.of(new float[]{1}));when(vectors.countExisting(List.of(401L))).thenReturn(1);List<Runnable> original=new CopyOnWriteArrayList<>();var first=recovered(vectors,embed,original::add);first.retryIndex(301L);FileEntity a=files.selectForUpdate(301L);assertEquals("RETRY_INDEX",a.getOperationKind());assertNotNull(a.getClaimToken());int remaining=Integer.parseInt(value("SELECT TIMESTAMPDIFF(SECOND,CURRENT_TIMESTAMP(6),claim_until) FROM knowledge_file WHERE id=301"));assertTrue(remaining>=898&&remaining<=900);
        assertThrows(BusinessException.class,()->first.retryIndex(301L));expire(301L);rebuildClaims();List<Runnable> recovered=new CopyOnWriteArrayList<>();var second=recovered(vectors,embed,recovered::add);ExecutorService pool=Executors.newFixedThreadPool(2);CyclicBarrier start=new CyclicBarrier(2);
        try {Callable<Boolean> call=()->{actor();try{start.await(5,TimeUnit.SECONDS);try{second.retryIndex(301L);return true;}catch(BusinessException refused){return false;}}finally{UserContext.remove();}};var x=pool.submit(call);var y=pool.submit(call);assertEquals(1,(x.get(10,TimeUnit.SECONDS)?1:0)+(y.get(10,TimeUnit.SECONDS)?1:0));assertEquals(1,recovered.size());String b=files.selectForUpdate(301L).getClaimToken();assertNotEquals(a.getClaimToken(),b);clearInvocations(vectors,embed);original.get(0).run();assertEquals(b,files.selectForUpdate(301L).getClaimToken());verifyNoInteractions(vectors,embed);recovered.get(0).run();assertEquals("SUCCESS",files.selectById(301L).getStatus());assertNull(files.selectForUpdate(301L).getOperationKind());clearInvocations(vectors,embed);second.retryIndex(301L);verifyNoInteractions(vectors,embed);}
        finally{pool.shutdownNow();}
    }
    @Test void expiryCannotBeRenewedAndOldOrCaseChangedTokensCannotFinishNewGeneration() throws Exception {
        recovery();var a=claims.claimRecovery(301L,201L,101L);execute("UPDATE knowledge_file SET claim_until=TIMESTAMPADD(SECOND,60,CURRENT_TIMESTAMP(6)) WHERE id=301");LocalDateTime before=files.selectForUpdate(301L).getClaimUntil();claims.checkActive(a);assertTrue(files.selectForUpdate(301L).getClaimUntil().isAfter(before));expire(301L);LocalDateTime expired=files.selectForUpdate(301L).getClaimUntil();assertThrows(CancellationException.class,()->claims.checkActive(a));assertEquals(expired,files.selectForUpdate(301L).getClaimUntil());assertFalse(claims.finishRecovery(a,"SUCCESS",null));assertFalse(claims.finishRecovery(a,"FAILED","old"));
        var b=claims.claimRecovery(301L,201L,101L);assertNotEquals(a.token(),b.token());assertFalse(claims.finishRecovery(a,"FAILED","old"));assertEquals(b.token(),files.selectForUpdate(301L).getClaimToken());execute("UPDATE knowledge_file SET claim_token='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa' WHERE id=301");assertEquals(0,files.finishRetryRecovery(301L,201L,101L,"AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA","SUCCESS",null));assertTrue(claims.finishRecovery(new FileOperationClaims.RetryClaim(301L,201L,101L,"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),"SUCCESS",null));
    }
    @Test void malformedMetadataMissingLeaseAndWrongCurrentOwnersNeverEnqueue() throws Exception {
        recovery();List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var service=recovered(vectors,embed,queue::add);
        for(String token:List.of("","1-1-1-1-1","not-a-uuid")){execute("UPDATE knowledge_file SET status='PROCESSING',operation_kind='RETRY_INDEX',claim_token='"+token+"',claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id=301");assertThrows(BusinessException.class,()->service.retryIndex(301L));assertFalse(service.getFileById(301L).isIndexRetryAllowed());}
        execute("UPDATE knowledge_file SET claim_token='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',claim_until=NULL WHERE id=301");assertThrows(BusinessException.class,()->service.retryIndex(301L));execute("UPDATE knowledge_file SET status='FAILED',operation_kind=NULL,claim_token=NULL,user_id=102 WHERE id=301");assertThrows(BusinessException.class,()->service.retryIndex(301L));execute("UPDATE knowledge_file SET user_id=101 WHERE id=301");execute("UPDATE knowledge SET user_id=102 WHERE id=201");assertThrows(BusinessException.class,()->service.retryIndex(301L));execute("UPDATE knowledge SET user_id=101 WHERE id=201");execute("DELETE FROM `user` WHERE id=101");assertThrows(BusinessException.class,()->service.retryIndex(301L));assertTrue(queue.isEmpty());verifyNoInteractions(vectors,embed);
    }
    @Test void workerReadsFreshCommittedSourceAndProviderSeesLiveClaimOutsideTransaction() throws Exception {
        recovery();List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);when(vectors.countExisting(List.of(401L))).thenReturn(1);var service=recovered(vectors,embed,queue::add);service.retryIndex(301L);execute("UPDATE knowledge_chunk SET content='fresh saved body' WHERE id=401");
        try(Connection observer=source.getConnection()){when(embed.embedBatch(List.of("fresh saved body"))).thenAnswer(c->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals("fresh saved body",value(observer,"SELECT content FROM knowledge_chunk WHERE id=401"));assertEquals("PROCESSING",value(observer,"SELECT status FROM knowledge_file WHERE id=301"));assertNotNull(value(observer,"SELECT claim_token FROM knowledge_file WHERE id=301"));return List.of(new float[]{1});});queue.get(0).run();assertEquals("SUCCESS",files.selectById(301L).getStatus());verify(embed).embedBatch(List.of("fresh saved body"));}
    }
    @Test void freshSourceLossOrReadFailureFinishesOnlyOwnLiveTokenWithoutProvider() throws Exception {
        recovery();List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var service=recovered(vectors,embed,queue::add);service.retryIndex(301L);chunks.deleteByFileId(301L);queue.remove(0).run();assertEquals("FAILED",files.selectById(301L).getStatus());assertNull(files.selectForUpdate(301L).getClaimToken());verifyNoInteractions(vectors,embed);
        execute("INSERT INTO knowledge_chunk(id,file_id,chunk_index,content) VALUES(403,301,0,'restored source')");ChunkMapper failing=mock(ChunkMapper.class,org.mockito.AdditionalAnswers.delegatesTo(chunks));doAnswer(c->{if("PROCESSING".equals(files.selectById(301L).getStatus()))throw new IllegalStateException("controlled read failure");return chunks.selectByFileId(301L);}).when(failing).selectByFileId(301L);var failed=new FileServiceImpl(mock(DocumentService.class),mock(OssService.class),knowledge(),files,failing,queue::add,mock(RetrievalService.class),vectors);failed.setFileOperations(claims);failed.setIndexingService(new IndexingServiceImpl(embed,vectors,failing,1));failed.retryIndex(301L);queue.remove(0).run();assertEquals("FAILED",files.selectById(301L).getStatus());assertEquals("INDEX",files.selectForUpdate(301L).getFailureStage());assertNull(files.selectForUpdate(301L).getClaimToken());verifyNoInteractions(vectors,embed);
    }
    @Test void lateUpsertAfterSuccessfulRecoveryAndPartialRealDeletionIsInvisibleToAuthenticatedSearch() throws Exception {
        recovery();List<Runnable> queue=new CopyOnWriteArrayList<>();Map<Long,SearchResult> remote=new ConcurrentHashMap<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);when(embed.embedBatch(anyList())).thenReturn(List.of(new float[]{1}));when(embed.embed(anyString())).thenReturn(new float[]{1});when(vectors.countExisting(anyList())).thenReturn(1);CountDownLatch sent=new CountDownLatch(1),release=new CountDownLatch(1);AtomicInteger calls=new AtomicInteger();
        doAnswer(c->{if(calls.incrementAndGet()==1){sent.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));}remote.put(401L,new SearchResult(301L,401L,"late provider body",.1));return null;}).when(vectors).insertBatch(anyLong(),anyList(),anyList());doAnswer(c->{remote.clear();return null;}).when(vectors).deleteByFileId(301L);
        var service=recovered(vectors,embed,queue::add);service.retryIndex(301L);Runnable a=queue.remove(0);ExecutorService pool=Executors.newSingleThreadExecutor();
        try{var old=pool.submit(a);assertTrue(sent.await(5,TimeUnit.SECONDS));expire(301L);service.retryIndex(301L);queue.remove(0).run();assertEquals("SUCCESS",files.selectById(301L).getStatus());FileMapper broken=mock(FileMapper.class,org.mockito.AdditionalAnswers.delegatesTo(files));doThrow(new IllegalStateException("controlled local row deletion failure")).when(broken).deleteById(301L);var deletion=service(broken,vectors,Runnable::run);assertThrows(IllegalStateException.class,()->deletion.deleteFile(301L));assertNotNull(files.selectById(301L));assertTrue(chunks.selectByFileId(301L).isEmpty());release.countDown();old.get(10,TimeUnit.SECONDS);assertTrue(remote.containsKey(401L));assertEquals("SUCCESS",files.selectById(301L).getStatus());
            when(vectors.search(any(),anyInt(),anyString())).thenAnswer(c->new ArrayList<>(remote.values()));var search=new VectorSearchServiceImpl(embed,vectors,mock(org.springframework.data.redis.core.RedisTemplate.class),files);search.setChunkMapper(chunks);assertTrue(search.searchForUser("q",5,101L).isEmpty());var tool=new FileSearchServiceImpl(search,new com.fasterxml.jackson.databind.ObjectMapper());assertFalse(tool.execute(Map.of("query","q")).contains("late provider body"));
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void terminalCleanupAndDisabledRetryClearResidualRecoveryIdentityWithoutResettingProcessing() throws Exception {
        recovery();String residual="UPDATE knowledge_file SET status='FAILED',failure_stage='INDEX',operation_kind='RETRY_INDEX',claim_token='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id=301";execute(residual);
        var cleanup=claims.claimCleanup(List.of(301L),201L);FileEntity occupied=files.selectForUpdate(301L);assertEquals("PROCESSING",occupied.getStatus());assertNull(occupied.getOperationKind());assertNull(occupied.getClaimToken());assertThrows(BusinessException.class,()->claims.claimRecovery(301L,201L,101L));claims.restore(cleanup);execute(residual);
        var off=new FileOperationClaims(files,new DataSourceTransactionManager(source));off.claimRetry(301L,201L);assertNull(files.selectForUpdate(301L).getOperationKind());assertNull(files.selectForUpdate(301L).getClaimUntil());off.finishRetry(301L,201L,"FAILED","retry failed");
        var live=claims.claimRecovery(301L,201L,101L);assertThrows(BusinessException.class,()->off.claimCleanup(List.of(301L),201L));assertEquals(live.token(),files.selectForUpdate(301L).getClaimToken());
    }
    @Test void authorizedEmptyFailedSourceIsCheckedUnderClaimLockWithoutOccupying() throws Exception {
        recovery();chunks.deleteByFileId(301L);FileEntity before=files.selectForUpdate(301L);List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var service=recovered(vectors,embed,queue::add);
        assertThrows(BusinessException.class,()->claims.claimRecovery(301L,201L,101L));assertThrows(BusinessException.class,()->service.retryIndex(301L));assertTrue(queue.isEmpty());FileEntity after=files.selectForUpdate(301L);assertEquals(before.getStatus(),after.getStatus());assertEquals(before.getFailureStage(),after.getFailureStage());assertEquals(before.getErrorMsg(),after.getErrorMsg());assertEquals(before.getOperationKind(),after.getOperationKind());assertEquals(before.getClaimToken(),after.getClaimToken());assertEquals(before.getClaimUntil(),after.getClaimUntil());verifyNoInteractions(vectors,embed);
        execute("UPDATE knowledge_file SET status='PROCESSING',operation_kind='RETRY_INDEX',claim_token='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',claim_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id=301");
        assertEquals("PROCESSING",service.retryIndex(301L).getStatus());assertEquals(1,queue.size());queue.remove(0).run();assertEquals("FAILED",files.selectById(301L).getStatus());assertEquals("INDEX",files.selectForUpdate(301L).getFailureStage());assertNull(files.selectForUpdate(301L).getClaimToken());verifyNoInteractions(vectors,embed);
    }
    @Test void realDeletionCanClearSourceBeforeRetryLockButRetryMustNotClaimRestoredEmptyFile() throws Exception {
        recovery();CountDownLatch entered=new CountDownLatch(1),resume=new CountDownLatch(1);FileMapper delayed=mock(FileMapper.class,org.mockito.AdditionalAnswers.delegatesTo(files));doAnswer(c->{entered.countDown();assertTrue(resume.await(5,TimeUnit.SECONDS));return files.lockRetryOwner(101L,201L);}).when(delayed).lockRetryOwner(101L,201L);
        var deferredClaims=new FileOperationClaims(delayed,new DataSourceTransactionManager(source));try(var ctx=new AnnotationConfigApplicationContext()){
            var props=ctx.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));ctx.registerBean(FileOperationClaims.class,()->deferredClaims);ctx.refresh();
            List<Runnable> queue=new CopyOnWriteArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var retry=recovered(vectors,embed,queue::add);retry.setFileOperations(deferredClaims);ExecutorService pool=Executors.newSingleThreadExecutor();
            try{var result=pool.submit(()->{actor();try{try{retry.retryIndex(301L);return "accepted";}catch(BusinessException denied){return "rejected";}}finally{UserContext.remove();}});assertTrue(entered.await(5,TimeUnit.SECONDS));
                FileMapper broken=mock(FileMapper.class,org.mockito.AdditionalAnswers.delegatesTo(files));doThrow(new IllegalStateException("controlled local row delete failure")).when(broken).deleteById(301L);var deletion=service(broken,vectors,Runnable::run);assertThrows(IllegalStateException.class,()->deletion.deleteFile(301L));assertTrue(chunks.selectByFileId(301L).isEmpty());FileEntity restored=files.selectForUpdate(301L);assertEquals("FAILED",restored.getStatus());clearInvocations(vectors,embed);resume.countDown();assertEquals("rejected",result.get(10,TimeUnit.SECONDS));assertTrue(queue.isEmpty());FileEntity after=files.selectForUpdate(301L);assertEquals(restored.getStatus(),after.getStatus());assertEquals(restored.getErrorMsg(),after.getErrorMsg());assertEquals(restored.getClaimToken(),after.getClaimToken());assertEquals(restored.getClaimUntil(),after.getClaimUntil());verifyNoInteractions(vectors,embed);
            }finally{resume.countDown();pool.shutdownNow();}
        }
    }
    @Test void sourceExistenceFailureRollsBackBeforeTokenOrQueueAndDoesNotAffectSuccessNoop() throws Exception {
        recovery();FileMapper uncertain=mock(FileMapper.class,org.mockito.AdditionalAnswers.delegatesTo(files));doThrow(new IllegalStateException("controlled source existence query failure")).when(uncertain).hasSavedChunks(301L);var uncertainClaims=new FileOperationClaims(uncertain,new DataSourceTransactionManager(source));
        try(var ctx=new AnnotationConfigApplicationContext()){
            var props=ctx.getEnvironment().getPropertySources();props.remove("systemEnvironment");props.remove("systemProperties");props.addFirst(new MapPropertySource("controlled-recovery",Map.of("indexing.retry-recovery.enabled","true","indexing.retry-recovery.lease-seconds","900")));ctx.registerBean(FileOperationClaims.class,()->uncertainClaims);ctx.refresh();List<Runnable> queue=new ArrayList<>();var vectors=mock(VectorStoreService.class);var embed=mock(EmbeddingService.class);var service=recovered(vectors,embed,queue::add);service.setFileOperations(uncertainClaims);FileEntity before=files.selectForUpdate(301L);
            assertThrows(IllegalStateException.class,()->service.retryIndex(301L));assertTrue(queue.isEmpty());FileEntity after=files.selectForUpdate(301L);assertEquals(before.getStatus(),after.getStatus());assertEquals(before.getErrorMsg(),after.getErrorMsg());assertEquals(before.getClaimToken(),after.getClaimToken());assertEquals(before.getClaimUntil(),after.getClaimUntil());verifyNoInteractions(vectors,embed);
            chunks.deleteByFileId(302L);assertEquals("SUCCESS",service.retryIndex(302L).getStatus());verify(uncertain,never()).hasSavedChunks(302L);verifyNoInteractions(vectors,embed);
        }
    }
}
