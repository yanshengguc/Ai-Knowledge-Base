package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.LearningRecordService;
import com.yansheng.aiknowledgebase.service.LearningCriteriaService;
import com.yansheng.aiknowledgebase.service.LearningAttemptService;
import com.yansheng.aiknowledgebase.service.LearningSelfCheckService;
import com.yansheng.aiknowledgebase.service.LearningFeedbackHistoryService;
import com.yansheng.aiknowledgebase.service.LearningFeedbackService;
import com.yansheng.aiknowledgebase.service.LearningFeedbackProtocol;
import com.yansheng.aiknowledgebase.service.OssService;
import com.yansheng.aiknowledgebase.service.impl.OutlineIndexServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import com.yansheng.aiknowledgebase.vo.LearningSelfCheckVO;
import com.yansheng.aiknowledgebase.vo.LearningQuestionDraftVO;
import com.yansheng.aiknowledgebase.vo.LearningCriterionVO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.junit.jupiter.api.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Real MySQL/Connector-J/MyBatis integration, restricted to an explicitly supplied disposable DB.
 * No SpringBoot, application properties, cloud clients, existing port 3306, or real model calls.
 * Opt-in: -Daikb.learning.mysql.integration=true plus AIKB_LEARNING_MYSQL_URL/USER/PASSWORD.
 */
@Tag("integration")
class LearningRecordMySqlIntegrationTest {
    private static final long USER_A = 101L, USER_B = 102L, KNOW_A = 201L, KNOW_B = 202L;
    private static final long FILE_A = 301L, FILE_B = 302L, CHUNK_A = 401L, CHUNK_B = 402L;
    private static final String MARKDOWN = "# 章节\n认证确认身份，授权确认资源权限。\n原文含\"引号\"与emoji：😀";
    private static PooledDataSource dataSource;
    private static SqlSessionFactory sessions;
    private SqlSession session;
    private LearningRecordMapper records;
    private LearningRecordService service;
    private LearningSelfCheckService generation;
    private OutlineIndexServiceImpl outlines;
    private Long nodeId;

    @BeforeAll
    static void initializeIsolatedDatabase() throws Exception {
        assumeTrue(Boolean.getBoolean("aikb.learning.mysql.integration"), "Explicit disposable-MySQL opt-in is required");
        String url = System.getenv("AIKB_LEARNING_MYSQL_URL");
        String username = System.getenv("AIKB_LEARNING_MYSQL_USER");
        String password = System.getenv("AIKB_LEARNING_MYSQL_PASSWORD");
        assertNotNull(url, "Dedicated MySQL URL is required");
        assertNotNull(username, "Dedicated MySQL user is required");
        assertNotNull(password, "Dedicated MySQL password is required, empty is allowed for a disposable instance");
        assertNotEquals("root", username.toLowerCase(), "Use a user limited to the disposable database");
        String database = validateIsolatedUrl(url);
        dataSource = new PooledDataSource("com.mysql.cj.jdbc.Driver", url, username, password);
        try (Connection connection = dataSource.getConnection()) {
            try (var query = connection.createStatement(); ResultSet result = query.executeQuery("SELECT DATABASE()")) {
                assertTrue(result.next());
                assertEquals(database, result.getString(1), "Refuse writes outside the explicit disposable DB");
            }
            for (String sql : fixtureDdl()) execute(connection, sql);
            // This file is a single CREATE TABLE statement, with no USE or CREATE DATABASE.
            execute(connection, Files.readString(Path.of("docs/migrations/20261007-learning-record.sql"), StandardCharsets.UTF_8));
            execute(connection, Files.readString(Path.of("docs/migrations/20261008-learning-answer-attempt.sql"), StandardCharsets.UTF_8));
            execute(connection, Files.readString(Path.of("docs/migrations/20261008-learning-question-criteria.sql"), StandardCharsets.UTF_8));
            execute(connection, Files.readString(Path.of("docs/migrations/20261009-learning-feedback-history.sql"), StandardCharsets.UTF_8));
        }
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        for (String mapper : List.of("LearningRecord", "LearningAttempt", "LearningCriteria", "LearningFeedbackHistory", "Outline", "Chunk", "File", "Knowledge")) {
            String resource = "mapper/" + mapper + "Mapper.xml";
            try (var xml = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
            }
        }
        configuration.setEnvironment(new Environment("isolated-learning-it", new JdbcTransactionFactory(), dataSource));
        sessions = new SqlSessionFactoryBuilder().build(configuration);
    }

    @BeforeEach
    void fixtures() throws Exception {
        session = sessions.openSession(true);
        Connection connection = session.getConnection();
        execute(connection, "DELETE FROM knowledge WHERE user_id IN (101,102)");
        execute(connection, "DELETE FROM `user` WHERE id IN (101,102)");
        execute(connection, "INSERT INTO `user` (id,username,password,nickname,role) VALUES (101,'learning-it-a','fixture','A','user'),(102,'learning-it-b','fixture','B','user')");
        execute(connection, "INSERT INTO knowledge (id,title,author,user_id) VALUES (201,'fixture A','learning-it-a',101),(202,'fixture B','learning-it-b',102)");
        execute(connection, "INSERT INTO knowledge_file (id,user_id,knowledge_id,file_name,file_type,status) VALUES (301,101,201,'a.md','text/markdown','SUCCESS'),(302,102,202,'b.md','text/markdown','SUCCESS')");
        update(connection, "INSERT INTO knowledge_chunk (id,file_id,chunk_index,content,content_length) VALUES (401,301,0,?,?)", MARKDOWN, MARKDOWN.length());
        update(connection, "INSERT INTO knowledge_chunk (id,file_id,chunk_index,content,content_length) VALUES (402,302,0,?,?)", MARKDOWN, MARKDOWN.length());
        user(USER_A);
        records = session.getMapper(LearningRecordMapper.class);
        outlines = outlineService(session);
        outlines.indexFile(FILE_A, MARKDOWN);
        outlines.indexFile(FILE_B, MARKDOWN);
        nodeId = session.getMapper(OutlineMapper.class).selectNodesByFileId(FILE_A).get(0).getId();
        generation = mock(LearningSelfCheckService.class);
        service = recordService(session, generation);
    }

    @AfterEach
    void closeSession() {
        UserContext.remove();
        if (session != null) session.close();
    }

    @Test
    void failedOutlineReplacementRollsBackOldNodesAndReferences() throws Exception {
        execute(session.getConnection(), "UPDATE knowledge_outline_node SET title='old navigation' WHERE file_id=301");
        execute(session.getConnection(), "UPDATE knowledge_file SET file_url='https://bucket.example/a.md' WHERE id=301");
        session.clearCache();
        LearningRecordVO created = service.create(nodeId);
        service.saveAnswer(created.getId(), "original fixture answer");
        Configuration config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        for (String mapper : List.of("Outline", "Chunk", "File", "Knowledge")) {
            String resource = "mapper/" + mapper + "Mapper.xml";
            try (var xml = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
            }
        }
        config.setEnvironment(new Environment("outline-spring-it", new SpringManagedTransactionFactory(), dataSource));
        SqlSessionTemplate springSql = new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
        OutlineMapper realMapper = springSql.getMapper(OutlineMapper.class);
        OutlineMapper failureMapper = mock(OutlineMapper.class, org.mockito.AdditionalAnswers.delegatesTo(realMapper));
        doThrow(new IllegalStateException("controlled ref insertion failure")).when(failureMapper).insertRefs(anyList());
        OssService original = mock(OssService.class);
        when(original.getContent("https://bucket.example/a.md")).thenAnswer(call -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),
                    "OSS reading must happen outside the write transaction");
            return MARKDOWN;
        });
        OutlineIndexServiceImpl replacement = new OutlineIndexServiceImpl(failureMapper,
                springSql.getMapper(ChunkMapper.class), springSql.getMapper(FileMapper.class),
                springSql.getMapper(KnowledgeMapper.class), original, new DataSourceTransactionManager(dataSource));

        assertThrows(IllegalStateException.class, () -> replacement.rebuild(FILE_A));

        session.clearCache();
        var restored = session.getMapper(OutlineMapper.class).selectNodesByFileId(FILE_A);
        assertEquals(1, restored.size(), "Replacement failure must leave the old navigation intact");
        assertEquals(nodeId, restored.get(0).getId());
        assertEquals("old navigation", restored.get(0).getTitle());
        var refs = session.getMapper(OutlineMapper.class).selectRefsByFileId(FILE_A);
        assertEquals(1, refs.size());
        assertEquals(nodeId, refs.get(0).getNodeId());
        assertEquals(401L, refs.get(0).getChunkId());
        assertEquals(MARKDOWN, session.getMapper(ChunkMapper.class).selectByFileId(FILE_A).get(0).getContent());
        assertEquals("original fixture answer", service.get(created.getId()).getAnswer());
        assertEquals("current", service.get(created.getId()).getSourceState());
    }

    @AfterAll
    static void removeOnlyFixtureTables() throws Exception {
        if (dataSource == null) return;
        // All connection creation above is gated to the random disposable database, never an app DB.
        try (Connection connection = dataSource.getConnection()) {
            for (String table : List.of("learning_feedback_history", "learning_question_criteria", "learning_answer_attempt", "learning_record", "learning_record_without_migration", "knowledge_outline_chunk",
                    "knowledge_outline_node", "knowledge_chunk", "knowledge_file", "knowledge", "user")) {
                execute(connection, "DROP TABLE IF EXISTS `" + table + "`");
            }
        } finally {
            dataSource.forceCloseAll();
        }
    }

    @Test
    void correctMigrationSupportsJsonGeneratedKeysAndServerReferenceVisibility() throws Exception {
        assertTrue(records.schemaAvailable());
        LearningRecordVO created = service.create(nodeId);
        assertNotNull(created.getId());
        assertTrue(created.getId() > 0);
        assertEquals(MARKDOWN, created.getSources().get(0).getContent());
        assertNull(created.getReferenceAnswer());
        LearningRecordEntity stored = records.selectById(created.getId(), USER_A);
        assertEquals(created.getId(), stored.getId());
        assertEquals("fixture-model", stored.getGenerationModel());
        assertEquals(MARKDOWN, new ObjectMapper().readTree(stored.getSourcesSnapshot()).get(0).get("content").asText());
        try (PreparedStatement query = session.getConnection().prepareStatement("SELECT JSON_VALID(sources_snapshot), reference_revealed FROM learning_record WHERE id=?")) {
            query.setLong(1, created.getId());
            try (ResultSet result = query.executeQuery()) {
                assertTrue(result.next()); assertEquals(1, result.getInt(1)); assertFalse(result.getBoolean(2));
            }
        }
        assertNull(service.get(created.getId()).getReferenceAnswer());
        assertEquals("参考解释", service.reveal(created.getId()).getReferenceAnswer());
        assertEquals("参考解释", service.reveal(created.getId()).getReferenceAnswer());
        assertTrue(records.selectById(created.getId(), USER_A).getReferenceRevealed());
    }

    @Test
    void escapedJsonLargerThanTextLimitRoundTripsCompleteTwelveThousandCharacters() throws Exception {
        String large = "\u0001".repeat(12000);
        update(session.getConnection(), "UPDATE knowledge_chunk SET content=?,content_length=? WHERE id=401", large, large.length());
        LearningRecordVO created = service.create(nodeId);
        String storedJson = records.selectById(created.getId(), USER_A).getSourcesSnapshot();
        assertTrue(storedJson.getBytes(StandardCharsets.UTF_8).length > 65535, "Fixture must exercise JSON beyond a TEXT column's limit");
        assertEquals(large, created.getSources().get(0).getContent());
        assertEquals(large, service.get(created.getId()).getSources().get(0).getContent());
    }

    @Test
    void ownershipJoinsProtectReadListAnswerRevealDeleteAndInsert() throws Exception {
        LearningRecordVO created = service.create(nodeId);
        assertNull(records.selectById(created.getId(), USER_B));
        assertTrue(records.selectRecent(USER_B, FILE_A).isEmpty());
        assertEquals(0, records.saveAnswer(created.getId(), USER_B, "other user's answer"));
        assertEquals(0, records.reveal(created.getId(), USER_B));
        assertEquals(0, records.delete(created.getId(), USER_B));
        LearningRecordEntity forged = records.selectById(created.getId(), USER_A);
        forged.setId(null); forged.setUserId(USER_B);
        assertEquals(0, records.insert(forged), "Insert also validates the current file owner");
        // A record's user_id alone must not bypass current file->knowledge ownership.
        execute(session.getConnection(), "UPDATE knowledge SET user_id=102 WHERE id=201");
        assertNull(records.selectById(created.getId(), USER_A));
        assertEquals(0, records.saveAnswer(created.getId(), USER_A, "ownership changed"));
        assertEquals(0, records.reveal(created.getId(), USER_A));
        assertEquals(0, records.delete(created.getId(), USER_A));
    }

    @Test
    void recentListIsBoundedToTwentyAndOrderedByStableIdTieBreaker() {
        LearningRecordVO first = service.create(nodeId);
        LearningRecordEntity template = records.selectById(first.getId(), USER_A);
        template.setGeneratedAt(template.getGeneratedAt().minusDays(1));
        List<Long> inserted = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            template.setId(null);
            assertEquals(1, records.insert(template));
            inserted.add(template.getId());
        }
        List<LearningRecordEntity> latest = records.selectRecent(USER_A, FILE_A);
        assertEquals(20, latest.size());
        // The original row has a later current timestamp; all 25 extra rows have the same earlier date.
        assertEquals(first.getId(), latest.get(0).getId());
        for (int i = 1; i < 20; i++) assertEquals(inserted.get(25 - i), latest.get(i).getId());
    }

    @Test
    void concurrentFirstAnswersNeverOverwriteAndExactWinningRetryIsIdempotent() throws Exception {
        LearningRecordVO created = service.create(nodeId);
        CyclicBarrier start = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> requests = List.of(
                    () -> concurrentSqlAnswer(start, created.getId(), "first A"),
                    () -> concurrentSqlAnswer(start, created.getId(), "first B"));
            var outcomes = workers.invokeAll(requests, 10, TimeUnit.SECONDS);
            List<Integer> changed = List.of(outcomes.get(0).get(), outcomes.get(1).get()).stream().sorted().toList();
            assertEquals(List.of(0, 1), changed);
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
        LearningRecordEntity saved = records.selectById(created.getId(), USER_A);
        assertTrue(List.of("first A", "first B").contains(saved.getAnswer()));
        assertFalse(saved.getAnsweredAfterReveal());
        LocalDateTime firstTimestamp = saved.getAnsweredAt();
        assertEquals(saved.getAnswer(), service.saveAnswer(created.getId(), saved.getAnswer()).getAnswer());
        assertEquals(firstTimestamp, records.selectById(created.getId(), USER_A).getAnsweredAt());
        assertThrows(BusinessException.class, () -> service.saveAnswer(created.getId(), "different answer"));
        assertEquals(saved.getAnswer(), records.selectById(created.getId(), USER_A).getAnswer());
    }

    @Test
    void simultaneousSameAnswerServiceRetriesBothReturnSameStoredFact() throws Exception {
        LearningRecordVO created = service.create(nodeId);
        CyclicBarrier start = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        try {
            Callable<String> request = () -> {
                user(USER_A);
                try (SqlSession separate = sessions.openSession(true)) {
                    LearningRecordService local = recordService(separate, mock(LearningSelfCheckService.class));
                    start.await(5, TimeUnit.SECONDS);
                    return local.saveAnswer(created.getId(), "same exact answer").getAnswer();
                } finally { UserContext.remove(); }
            };
            var outcomes = workers.invokeAll(List.of(request, request), 10, TimeUnit.SECONDS);
            assertEquals("same exact answer", outcomes.get(0).get());
            assertEquals("same exact answer", outcomes.get(1).get());
        } finally { workers.shutdownNow(); assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS)); }
        assertEquals("same exact answer", records.selectById(created.getId(), USER_A).getAnswer());
    }

    @Test
    void exactOriginalWhitespaceAndServerRevealStateAreCapturedWithoutLaterRewrite() {
        LearningRecordVO before = service.create(nodeId);
        String answer = "  原答\n" + "字".repeat(3993) + "  ";
        assertEquals(4000, answer.length());
        LearningRecordVO answered = service.saveAnswer(before.getId(), answer);
        assertEquals(answer, answered.getAnswer());
        assertFalse(answered.getAnsweredAfterReveal());
        service.reveal(before.getId());
        assertFalse(service.get(before.getId()).getAnsweredAfterReveal());
        LearningRecordVO after = service.create(nodeId);
        service.reveal(after.getId());
        assertTrue(service.saveAnswer(after.getId(), "查看后回答").getAnsweredAfterReveal());
    }

    @Test
    void outlineAndChunkRebuildRetainOriginalAnswerAndSourceSnapshot() throws Exception {
        LearningRecordVO created = service.create(nodeId);
        service.saveAnswer(created.getId(), "原始回答");
        outlines.indexFile(FILE_A, MARKDOWN);
        assertEquals(1, count("SELECT COUNT(*) FROM learning_record WHERE id=" + created.getId()));
        assertEquals("current", service.get(created.getId()).getSourceState(), "Unchanged navigation preserves the original node");
        assertEquals(nodeId, session.getMapper(OutlineMapper.class).selectNodesByFileId(FILE_A).get(0).getId());
        execute(session.getConnection(), "DELETE FROM knowledge_chunk WHERE file_id=301");
        update(session.getConnection(), "INSERT INTO knowledge_chunk (id,file_id,chunk_index,content,content_length) VALUES (403,301,0,?,?)", "# 章节\n新正文", 9);
        // Raw JDBC bypasses MyBatis cache invalidation; inspect the new chunks, not the prior query cache.
        session.clearCache();
        outlines.indexFile(FILE_A, "# 章节\n新正文");
        LearningRecordVO restored = service.get(created.getId());
        assertEquals("changed", restored.getSourceState());
        assertEquals("原始回答", restored.getAnswer());
        assertEquals(MARKDOWN, restored.getSources().get(0).getContent());
        assertEquals(CHUNK_A, restored.getSources().get(0).getChunkId());
    }

    @Test
    void fileKnowledgeAndUserForeignKeysDeleteOnlyTheirLearningRecords() throws Exception {
        LearningRecordVO a = service.create(nodeId);
        user(USER_B);
        Long bNode = session.getMapper(OutlineMapper.class).selectNodesByFileId(FILE_B).get(0).getId();
        LearningRecordVO b = service.create(bNode);
        execute(session.getConnection(), "DELETE FROM knowledge_file WHERE id=301");
        assertEquals(0, count("SELECT COUNT(*) FROM learning_record WHERE id=" + a.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM learning_record WHERE id=" + b.getId()));
        execute(session.getConnection(), "DELETE FROM knowledge WHERE id=202");
        assertEquals(0, count("SELECT COUNT(*) FROM learning_record WHERE id=" + b.getId()));
        // Recreate an A file; deleting the fixture user alone exercises the direct user FK.
        execute(session.getConnection(), "INSERT INTO knowledge_file (id,user_id,knowledge_id,file_name,status) VALUES (303,101,201,'a2.md','SUCCESS')");
        update(session.getConnection(), "INSERT INTO knowledge_chunk (id,file_id,chunk_index,content,content_length) VALUES (404,303,0,?,?)", MARKDOWN, MARKDOWN.length());
        user(USER_A); outlines.indexFile(303L, MARKDOWN);
        Long another = session.getMapper(OutlineMapper.class).selectNodesByFileId(303L).get(0).getId();
        LearningRecordVO userRecord = service.create(another);
        execute(session.getConnection(), "DELETE FROM `user` WHERE id=101");
        assertEquals(0, count("SELECT COUNT(*) FROM learning_record WHERE id=" + userRecord.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM knowledge_file WHERE id=303"), "User FK is tested independently of file deletion");
    }

    @Test
    void absentMigrationIsUnavailableBeforeAnyQuestionGeneration() throws Exception {
        execute(session.getConnection(), "RENAME TABLE learning_record TO learning_record_without_migration");
        try {
            assertFalse(records.schemaAvailable());
            assertFalse(service.status().isAvailable());
            assertThrows(BusinessException.class, () -> service.create(nodeId));
            verify(generation, never()).generate(anyLong());
        } finally { execute(session.getConnection(), "RENAME TABLE learning_record_without_migration TO learning_record"); }
    }

    @Test
    void wrongCascadeIsUnavailableAndCreateIfNotExistsDoesNotRepairIt() throws Exception {
        execute(session.getConnection(), "ALTER TABLE learning_record DROP FOREIGN KEY fk_learning_record_file");
        execute(session.getConnection(), "ALTER TABLE learning_record ADD CONSTRAINT fk_learning_record_file FOREIGN KEY(file_id) REFERENCES knowledge_file(id) ON DELETE RESTRICT");
        try {
            execute(session.getConnection(), Files.readString(Path.of("docs/migrations/20261007-learning-record.sql"), StandardCharsets.UTF_8));
            assertFalse(records.schemaAvailable());
            assertThrows(BusinessException.class, () -> service.create(nodeId));
            verify(generation, never()).generate(anyLong());
        } finally {
            execute(session.getConnection(), "ALTER TABLE learning_record DROP FOREIGN KEY fk_learning_record_file");
            execute(session.getConnection(), "ALTER TABLE learning_record ADD CONSTRAINT fk_learning_record_file FOREIGN KEY(file_id) REFERENCES knowledge_file(id) ON DELETE CASCADE");
        }
    }

    @Test
    void wrongAnswerColumnTypeMustNotBeAdvertisedAsAvailable() throws Exception {
        execute(session.getConnection(), "ALTER TABLE learning_record MODIFY answer VARCHAR(1) NULL");
        try {
            assertFalse(records.schemaAvailable(), "VARCHAR(1) cannot preserve a valid answer; readiness must reject an existing wrong table");
        } finally { execute(session.getConnection(), "ALTER TABLE learning_record MODIFY answer TEXT NULL"); }
    }

    @Test
    void wrongSourceSnapshotTypeMustNotBeAdvertisedAsAvailable() throws Exception {
        execute(session.getConnection(), "ALTER TABLE learning_record MODIFY sources_snapshot TEXT NOT NULL");
        try {
            assertFalse(records.schemaAvailable(), "TEXT is not the required JSON snapshot storage and cannot hold the escaped boundary fixture");
        } finally { execute(session.getConnection(), "ALTER TABLE learning_record MODIFY sources_snapshot JSON NOT NULL"); }
    }

    @Test
    void nodeCascadeMustNotBeAdvertisedAsAvailable() throws Exception {
        execute(session.getConnection(), "ALTER TABLE learning_record ADD CONSTRAINT fk_learning_record_node FOREIGN KEY(original_node_id) REFERENCES knowledge_outline_node(id) ON DELETE CASCADE");
        try {
            assertFalse(records.schemaAvailable(), "A node foreign key could erase snapshots during outline rebuild");
            assertThrows(BusinessException.class, () -> service.create(nodeId));
            verify(generation, never()).generate(anyLong());
        } finally { execute(session.getConnection(), "ALTER TABLE learning_record DROP FOREIGN KEY fk_learning_record_node"); }
    }

    @Test
    void fabricatedAnswerDefaultMustNotBeAdvertisedAsAvailable() throws Exception {
        assertWrongDefaultRejected("answer TEXT NULL DEFAULT ('fabricated answer')", "answer TEXT NULL");
    }

    @Test
    void fabricatedRevealFactDefaultMustNotBeAdvertisedAsAvailable() throws Exception {
        assertWrongDefaultRejected("answered_after_reveal BOOLEAN NULL DEFAULT TRUE", "answered_after_reveal BOOLEAN NULL DEFAULT NULL");
    }

    @Test
    void fabricatedAnswerTimeDefaultMustNotBeAdvertisedAsAvailable() throws Exception {
        assertWrongDefaultRejected("answered_at DATETIME NULL DEFAULT CURRENT_TIMESTAMP", "answered_at DATETIME NULL DEFAULT NULL");
    }

    private void assertWrongDefaultRejected(String incompatibleColumn, String restoredColumn) throws Exception {
        execute(session.getConnection(), "ALTER TABLE learning_record MODIFY " + incompatibleColumn);
        session.clearCache();
        try {
            assertFalse(records.schemaAvailable(), "An omitted answer fact must initially remain NULL");
            assertThrows(BusinessException.class, () -> service.create(nodeId));
            verify(generation, never()).generate(anyLong());
        } finally {
            execute(session.getConnection(), "ALTER TABLE learning_record MODIFY " + restoredColumn);
            session.clearCache();
        }
    }

    private static String validateIsolatedUrl(String url) {
        assertTrue(url.startsWith("jdbc:mysql://"), "Only a dedicated single-host MySQL URL is permitted");
        URI uri = URI.create(url.substring("jdbc:".length()));
        assertTrue(List.of("127.0.0.1", "localhost").contains(uri.getHost()), "Only loopback is permitted");
        assertTrue(uri.getPort() > 0 && uri.getPort() <= 65535 && uri.getPort() != 3306, "Existing port 3306 is forbidden");
        assertNull(uri.getUserInfo()); assertNull(uri.getFragment());
        assertNotNull(uri.getPath());
        assertTrue(uri.getPath().matches("/aikb_learning_it_[0-9a-f]{12}"), "Only the named disposable database is permitted");
        if (uri.getRawQuery() != null) {
            for (String option : uri.getRawQuery().split("&")) {
                assertTrue(List.of("useSSL=false", "allowPublicKeyRetrieval=true", "serverTimezone=UTC",
                        "serverTimezone=Asia/Shanghai", "characterEncoding=UTF-8").contains(option), "Unapproved JDBC option");
            }
        }
        return uri.getPath().substring(1);
    }

    @Test void reanswersPreserveOriginalExactTextAndSavedRevealFact() throws Exception {
        var mapper=session.getMapper(LearningAttemptMapper.class);
        var again=new LearningAttemptService(service,mapper);
        var record=service.create(nodeId);
        String key="bddc2c29-1932-42f7-a9d7-6ed1fd7edc23";
        assertTrue(again.available());
        assertThrows(BusinessException.class, () -> again.save(record.getId(),key,"未保存原答"));
        LearningAnswerAttempt bypass=new LearningAnswerAttempt(); bypass.setRecordId(record.getId());
        bypass.setRequestId(key); bypass.setAnswer("bypass");
        assertEquals(0,mapper.insert(bypass,USER_A),"SQL also requires a first answer");
        service.saveAnswer(record.getId(),"  第一份\n原答 😀  ");
        var saved=again.save(record.getId(),key,"  第二份\n答案 😀  ");
        assertNotNull(saved.getId()); assertNotNull(saved.getAnsweredAt());
        assertEquals("  第二份\n答案 😀  ",saved.getAnswer()); assertFalse(saved.getAnsweredAfterReveal());
        service.reveal(record.getId());
        var retried=again.save(record.getId(),key.toUpperCase(),saved.getAnswer());
        assertEquals(saved,retried,"Retry preserves ID, time and earlier reveal fact");
        assertThrows(BusinessException.class, () -> again.save(record.getId(),key,"覆盖旧答"));
        var after=again.save(record.getId(),"baa3c9d0-6d64-49e1-ae8b-63cf2088c5cb","看解释后复述");
        assertTrue(after.getAnsweredAfterReveal());
        assertEquals("  第一份\n原答 😀  ",service.get(record.getId()).getAnswer());
        assertFalse(service.get(record.getId()).getAnsweredAfterReveal());
        assertEquals(2,again.list(record.getId()).size());
        verify(generation,times(1)).generate(nodeId); // Reanswer has no model call.
    }

    @Test void childReadsAndWritesRespectCurrentOwnerAndCascade() throws Exception {
        var mapper=session.getMapper(LearningAttemptMapper.class);
        var again=new LearningAttemptService(service,mapper);
        var record=service.create(nodeId); service.saveAnswer(record.getId(),"首次回答");
        String key="28c9c6f6-6215-4851-9e1b-0740f1e9e601";
        again.save(record.getId(),key,"本人再次回答");
        user(USER_B);
        assertThrows(BusinessException.class, () -> again.list(record.getId()));
        assertThrows(BusinessException.class, () -> again.save(record.getId(),key,"他人写入"));
        assertNull(mapper.selectByRequest(record.getId(),USER_B,key));
        assertTrue(mapper.selectRecent(record.getId(),USER_B).isEmpty());
        user(USER_A);
        execute(session.getConnection(),"UPDATE knowledge SET user_id=102 WHERE id=201"); session.clearCache();
        assertThrows(BusinessException.class, () -> again.list(record.getId()));
        assertNull(mapper.selectByRequest(record.getId(),USER_A,key));
        LearningAnswerAttempt next=new LearningAnswerAttempt(); next.setRecordId(record.getId());
        next.setRequestId("4be417a7-1e7e-4686-9dba-64d7cb0bbbfe"); next.setAnswer("old owner");
        assertEquals(0,mapper.insert(next,USER_A));
        execute(session.getConnection(),"UPDATE knowledge SET user_id=101 WHERE id=201"); session.clearCache();
        service.delete(record.getId());
        assertEquals(0,count("SELECT COUNT(*) FROM learning_answer_attempt WHERE record_id="+record.getId()));
    }

    @Test void changedSourceRetainsSameQuestionSnapshotAndReanswers() throws Exception {
        var record=service.create(nodeId); service.saveAnswer(record.getId(),"首次原答");
        var again=new LearningAttemptService(service,session.getMapper(LearningAttemptMapper.class));
        update(session.getConnection(),"UPDATE knowledge_chunk SET content=? WHERE id=401","changed fixture source"); session.clearCache();
        again.save(record.getId(),"6f295732-c835-4e2b-9404-63b42fcde2b3","按照原题再答");
        var original=service.get(record.getId());
        assertEquals("changed",original.getSourceState()); assertEquals(record.getQuestion(),original.getQuestion());
        assertEquals(MARKDOWN,original.getSources().get(0).getContent());
        assertEquals(1,again.list(record.getId()).size());
    }

    @Test void recentReanswersAreBoundedAndStableWithinSameSecond() throws Exception {
        var record=service.create(nodeId); service.saveAnswer(record.getId(),"首次原答");
        var mapper=session.getMapper(LearningAttemptMapper.class);
        for (int i=0;i<25;i++) {
            var item=new LearningAnswerAttempt(); item.setRecordId(record.getId());
            item.setRequestId(String.format("00000000-0000-4000-8000-%012d",i)); item.setAnswer("answer-"+i);
            assertEquals(1,mapper.insert(item,USER_A));
        }
        execute(session.getConnection(),"UPDATE learning_answer_attempt SET answered_at='2026-10-08 01:00:00'"); session.clearCache();
        var recent=mapper.selectRecent(record.getId(),USER_A);
        assertEquals(20,recent.size()); assertEquals("answer-24",recent.get(0).getAnswer());
        assertEquals("answer-5",recent.get(19).getAnswer());
    }

    @Test void concurrentSubmissionKeepsOnlyOneImmutableChild() throws Exception {
        var record=service.create(nodeId); service.saveAnswer(record.getId(),"首次原答");
        for (boolean same : List.of(true,false)) {
            String key=java.util.UUID.randomUUID().toString();
            var barrier=new CyclicBarrier(2); var pool=Executors.newFixedThreadPool(2);
            try {
                List<Callable<String>> jobs=new ArrayList<>();
                for (int i=0;i<2;i++) {
                    final String answer=same?"same retry":"answer-"+i;
                    jobs.add(() -> {
                        user(USER_A);
                        try {
                            SqlSessionTemplate sql=new SqlSessionTemplate(sessions);
                            var real=sql.getMapper(LearningAttemptMapper.class);
                            var guarded=mock(LearningAttemptMapper.class,org.mockito.AdditionalAnswers.delegatesTo(real));
                            when(guarded.selectByRequest(record.getId(),USER_A,key)).thenAnswer(call -> {
                                var found=real.selectByRequest(record.getId(),USER_A,key);
                                if (found==null) barrier.await(10,TimeUnit.SECONDS);
                                return found;
                            });
                            var again=new LearningAttemptService(recordService(sql,mock(LearningSelfCheckService.class)),guarded);
                            try { return again.save(record.getId(),key,answer).getAnswer(); }
                            catch (BusinessException conflict) { return "CONFLICT"; }
                        } finally { UserContext.remove(); }
                    });
                }
                var futures=pool.invokeAll(jobs,20,TimeUnit.SECONDS);
                var results=List.of(futures.get(0).get(),futures.get(1).get());
                assertEquals(1,count("SELECT COUNT(*) FROM learning_answer_attempt WHERE record_id="+record.getId()+" AND request_id='"+key+"'"));
                assertEquals(same?0:1,results.stream().filter("CONFLICT"::equals).count());
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void missingAttemptTableLeavesOriginalRecordsAvailable() throws Exception {
        execute(session.getConnection(),"RENAME TABLE learning_answer_attempt TO learning_answer_attempt_missing"); session.clearCache();
        try {
            assertFalse(new LearningAttemptService(service,session.getMapper(LearningAttemptMapper.class)).available());
            assertTrue(service.status().isAvailable());
        } finally { execute(session.getConnection(),"RENAME TABLE learning_answer_attempt_missing TO learning_answer_attempt"); session.clearCache(); }
    }

    @Test void missingAttemptUniqueConstraintCannotReportAvailable() throws Exception {
        execute(session.getConnection(),"ALTER TABLE learning_answer_attempt DROP INDEX uq_learning_attempt_request"); session.clearCache();
        try { assertFalse(session.getMapper(LearningAttemptMapper.class).schemaAvailable()); }
        finally { execute(session.getConnection(),"ALTER TABLE learning_answer_attempt ADD UNIQUE KEY uq_learning_attempt_request(record_id,request_id)"); session.clearCache(); }
    }

    @Test void wrongAttemptCascadeCannotReportAvailable() throws Exception {
        execute(session.getConnection(),"ALTER TABLE learning_answer_attempt DROP FOREIGN KEY fk_learning_attempt_record");
        execute(session.getConnection(),"ALTER TABLE learning_answer_attempt ADD CONSTRAINT fk_learning_attempt_record FOREIGN KEY(record_id) REFERENCES learning_record(id) ON DELETE RESTRICT"); session.clearCache();
        try { assertFalse(session.getMapper(LearningAttemptMapper.class).schemaAvailable()); }
        finally {
            execute(session.getConnection(),"ALTER TABLE learning_answer_attempt DROP FOREIGN KEY fk_learning_attempt_record");
            execute(session.getConnection(),"ALTER TABLE learning_answer_attempt ADD CONSTRAINT fk_learning_attempt_record FOREIGN KEY(record_id) REFERENCES learning_record(id) ON DELETE CASCADE"); session.clearCache();
        }
    }

    @Test void prefixAttemptUniqueKeyCannotReportAvailable() throws Exception {
        execute(session.getConnection(),"ALTER TABLE learning_answer_attempt DROP INDEX uq_learning_attempt_request");
        execute(session.getConnection(),"ALTER TABLE learning_answer_attempt ADD UNIQUE KEY uq_learning_attempt_request(record_id,request_id(1))"); session.clearCache();
        try { assertFalse(session.getMapper(LearningAttemptMapper.class).schemaAvailable(),"A UUID prefix cannot identify independent submissions"); }
        finally {
            execute(session.getConnection(),"ALTER TABLE learning_answer_attempt DROP INDEX uq_learning_attempt_request");
            execute(session.getConnection(),"ALTER TABLE learning_answer_attempt ADD UNIQUE KEY uq_learning_attempt_request(record_id,request_id)"); session.clearCache();
        }
    }

    @Test void reviewUsesAllRecordsRatherThanFilteringLatestTwenty() throws Exception {
        var oldest = service.create(nodeId);
        service.saveAnswer(oldest.getId(), "first answer");
        update(session.getConnection(), "UPDATE learning_record SET answered_at=NOW()-INTERVAL 25 HOUR WHERE id=?", oldest.getId());
        for (int i=0; i<25; i++) service.create(nodeId);
        session.clearCache();
        assertEquals(20, records.selectRecent(USER_A, FILE_A).size());
        assertFalse(records.selectRecent(USER_A, FILE_A).stream().anyMatch(r -> r.getId().equals(oldest.getId())));
        var queue = records.selectDueReviews(USER_A);
        assertEquals(1, queue.size());
        assertEquals(oldest.getId(), queue.get(0).getRecordId());
        assertEquals(queue.get(0).getLastAnsweredAt().plusHours(24), queue.get(0).getDueAt());
        assertEquals(FILE_A, queue.get(0).getFileId());
        assertEquals(201L, queue.get(0).getKnowledgeId());
    }

    @Test void reviewCutoffOwnershipAndStableLimit() throws Exception {
        var ids = new java.util.ArrayList<Long>();
        for (int i=0; i<25; i++) {
            var record=service.create(nodeId); service.saveAnswer(record.getId(), "answered"); ids.add(record.getId());
        }
        execute(session.getConnection(), "UPDATE learning_record SET answered_at=NOW()-INTERVAL 24 HOUR");
        var fresh=service.create(nodeId); service.saveAnswer(fresh.getId(), "recent answer");
        session.clearCache();
        var queue=records.selectDueReviews(USER_A);
        assertEquals(20, queue.size());
        assertEquals(ids.subList(0,20), queue.stream().map(r -> r.getRecordId()).toList());
        assertTrue(records.selectDueReviews(USER_B).isEmpty());
        execute(session.getConnection(), "UPDATE knowledge SET user_id=102 WHERE id=201"); session.clearCache();
        assertTrue(records.selectDueReviews(USER_A).isEmpty());
        assertTrue(records.selectDueReviews(USER_B).isEmpty(), "New author cannot inherit old user's answers");
    }

    @Test void reviewUsesMaximumOfEveryAnswerAndRetryDoesNotPostpone() throws Exception {
        var record=service.create(nodeId); service.saveAnswer(record.getId(), "original");
        update(session.getConnection(), "UPDATE learning_record SET answered_at=NOW()-INTERVAL 3 DAY WHERE id=?", record.getId());
        var again=new LearningAttemptService(service, session.getMapper(LearningAttemptMapper.class));
        var first=again.save(record.getId(), "aa090638-fd24-4983-b086-a58e7ee48d58", "reviewed");
        session.clearCache(); assertTrue(records.selectDueReviews(USER_A).isEmpty());
        update(session.getConnection(), "UPDATE learning_answer_attempt SET answered_at=NOW()-INTERVAL 2 DAY WHERE id=?", first.getId());
        session.clearCache();
        var before=records.selectDueReviews(USER_A).get(0);
        again.save(record.getId(), first.getRequestId(), first.getAnswer()); session.clearCache();
        assertEquals(before.getDueAt(), records.selectDueReviews(USER_A).get(0).getDueAt());
        for (int i=0; i<25; i++) again.save(record.getId(), String.format("00000000-0000-4000-8000-%012d",i), "another");
        execute(session.getConnection(), "UPDATE learning_answer_attempt SET answered_at=NOW()-INTERVAL 2 DAY");
        update(session.getConnection(), "UPDATE learning_answer_attempt SET answered_at=NOW() WHERE id=?", first.getId());
        session.clearCache();
        assertTrue(records.selectDueReviews(USER_A).isEmpty(), "A recent low-ID attempt outside the latest20 by ID must count");
        update(session.getConnection(), "UPDATE learning_record SET answered_at=NOW()+INTERVAL 1 HOUR WHERE id=?", record.getId());
        session.clearCache(); assertTrue(records.selectDueReviews(USER_A).isEmpty(), "First answer participates in maximum too");
    }

    private LearningRecordService recordService(SqlSession sql, LearningSelfCheckService questions) {
        OutlineIndexServiceImpl sourceOutlines = outlineService(sql);
        ChunkMapper sourceChunks = sql.getMapper(ChunkMapper.class);
        when(questions.generate(anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(0);
            var detail = sourceOutlines.getNodeDetail(id);
            LearningSelfCheckVO generated = new LearningSelfCheckVO();
            generated.setNodeId(id); generated.setFileId(detail.getFileId()); generated.setTitle(detail.getTitle());
            generated.setQuestion("解释本节的关键区别？"); generated.setReferenceAnswer("参考解释");
            generated.setSources(sourceChunks.selectSearchResultsByIds(UserContext.getUserId(),
                    detail.getSourceChunks().stream().map(ref -> ref.getChunkId()).toList()));
            return generated;
        });
        return new LearningRecordService(sql.getMapper(LearningRecordMapper.class), questions, sourceOutlines,
                sourceChunks, new ObjectMapper(), true, "fixture-model", mock(LearningCriteriaService.class));
    }

    private LearningRecordService criteriaService(boolean failChild) throws Exception {
        Configuration config = new Configuration(); config.setMapUnderscoreToCamelCase(true);
        for (String mapper : List.of("LearningRecord", "LearningCriteria", "Outline", "Chunk", "File", "Knowledge")) {
            String resource="mapper/"+mapper+"Mapper.xml";
            try (var xml=Resources.getResourceAsStream(resource)) { new XMLMapperBuilder(xml,config,resource,config.getSqlFragments()).parse(); }
        }
        config.setEnvironment(new Environment("criteria-spring-it",new SpringManagedTransactionFactory(),dataSource));
        SqlSessionTemplate sql=new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
        var criteriaMapper=sql.getMapper(LearningCriteriaMapper.class);
        if (failChild) {
            criteriaMapper=mock(LearningCriteriaMapper.class,org.mockito.AdditionalAnswers.delegatesTo(criteriaMapper));
            doThrow(new org.springframework.dao.DataIntegrityViolationException("controlled child failure"))
                    .when(criteriaMapper).insert(anyLong(),anyLong(),anyString());
        }
        var sourceOutlines=new OutlineIndexServiceImpl(sql.getMapper(OutlineMapper.class),sql.getMapper(ChunkMapper.class),
                sql.getMapper(FileMapper.class),sql.getMapper(KnowledgeMapper.class),mock(OssService.class),new DataSourceTransactionManager(dataSource));
        var sourceChunks=sql.getMapper(ChunkMapper.class);
        when(generation.generateWithCriteria(anyLong())).thenAnswer(call -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),"Paid generation must stay outside transactions");
            Long id=call.getArgument(0); var detail=sourceOutlines.getNodeDetail(id); var draft=new LearningQuestionDraftVO();
            draft.setNodeId(id); draft.setFileId(detail.getFileId()); draft.setTitle(detail.getTitle());
            draft.setQuestion("认证是否等同于资源授权？"); draft.setReferenceAnswer("需另外授权检查。");
            draft.setSources(sourceChunks.selectSearchResultsByIds(UserContext.getUserId(),detail.getSourceChunks().stream().map(ref->ref.getChunkId()).toList()));
            draft.setCriteria(List.of(new LearningCriterionVO("区分身份与权限",CHUNK_A,"认证确认身份，授权确认资源权限。"))); return draft;
        });
        var criteria=new LearningCriteriaService(criteriaMapper,sql.getMapper(LearningRecordMapper.class),new DataSourceTransactionManager(dataSource),new ObjectMapper(),true);
        return new LearningRecordService(sql.getMapper(LearningRecordMapper.class),generation,sourceOutlines,sourceChunks,new ObjectMapper(),true,"fixture-model",criteria);
    }

    @Test void criteriaFailureRollsBackTheInsertedParentInSpringMyBatisTransaction() throws Exception {
        var enabled=criteriaService(true); int before=count("SELECT COUNT(*) FROM learning_record");
        assertThrows(BusinessException.class,()->enabled.create(nodeId));
        assertEquals(before,count("SELECT COUNT(*) FROM learning_record"));
        assertEquals(0,count("SELECT COUNT(*) FROM learning_question_criteria")); verify(generation,times(1)).generateWithCriteria(nodeId);
    }

    @Test void fixedCriteriaRemainHiddenThenUseHistoricalSnapshotAndCascade() throws Exception {
        var enabled=criteriaService(false); var created=enabled.create(nodeId);
        assertEquals("hidden",created.getCriteriaState()); assertTrue(created.getCriteria().isEmpty());
        var child=session.getMapper(LearningCriteriaMapper.class);
        assertNotNull(child.selectByRecord(created.getId(),USER_A)); assertNull(child.selectByRecord(created.getId(),USER_B));
        var revealed=enabled.reveal(created.getId()); assertEquals("available",revealed.getCriteriaState());
        var saved=enabled.saveAnswer(created.getId(),"只验证身份不代表有资源权限"); assertTrue(saved.getAnsweredAfterReveal());
        update(session.getConnection(),"UPDATE knowledge_chunk SET content=? WHERE id=401","新正文");
        session.clearCache(); var historical=enabled.get(created.getId());
        assertEquals("changed",historical.getSourceState()); assertEquals(revealed.getCriteria(),historical.getCriteria());
        user(USER_B); assertThrows(BusinessException.class,()->enabled.get(created.getId()));
        user(USER_A); enabled.delete(created.getId()); session.clearCache();
        assertEquals(0,count("SELECT COUNT(*) FROM learning_question_criteria")); verify(generation,times(1)).generateWithCriteria(nodeId);
    }

    @Test void missingChildOrMalformedQuoteDoesNotDisableOriginalAnswerOrOldQuestions() throws Exception {
        var legacy=service.create(nodeId); service.saveAnswer(legacy.getId(),"旧原答");
        var enabled=criteriaService(false); assertEquals("legacy",enabled.get(legacy.getId()).getCriteriaState());
        var created=enabled.create(nodeId); enabled.saveAnswer(created.getId(),"新原答");
        update(session.getConnection(),"UPDATE learning_question_criteria SET criteria=? WHERE record_id=?","[{\"point\":\"假的\",\"chunkId\":401,\"quote\":\"不存在\"}]",created.getId());
        assertEquals("unavailable",enabled.get(created.getId()).getCriteriaState()); assertEquals("新原答",enabled.get(created.getId()).getAnswer());
        execute(session.getConnection(),"RENAME TABLE learning_question_criteria TO criteria_temporarily_missing");
        try {
            assertEquals("unavailable",enabled.reveal(created.getId()).getCriteriaState()); assertEquals("旧原答",enabled.get(legacy.getId()).getAnswer());
            clearInvocations(generation); assertThrows(BusinessException.class,()->enabled.create(nodeId)); verifyNoInteractions(generation);
        } finally { execute(session.getConnection(),"RENAME TABLE criteria_temporarily_missing TO learning_question_criteria"); }
    }

    @Test void criteriaSchemaRejectsWrongStorageNullableJsonAndMissingCascade() throws Exception {
        var child=session.getMapper(LearningCriteriaMapper.class); assertTrue(child.schemaAvailable());
        for(String invalid:List.of("criteria TEXT NOT NULL,FOREIGN KEY(record_id) REFERENCES learning_record(id) ON DELETE CASCADE",
                "criteria JSON NULL,FOREIGN KEY(record_id) REFERENCES learning_record(id) ON DELETE CASCADE","criteria JSON NOT NULL")) {
            execute(session.getConnection(),"RENAME TABLE learning_question_criteria TO criteria_correct_schema");
            try {
                execute(session.getConnection(),"CREATE TABLE learning_question_criteria (record_id BIGINT NOT NULL PRIMARY KEY,"+invalid+") ENGINE=InnoDB");
                session.clearCache(); // Raw JDBC DDL does not invalidate MyBatis's session query cache.
                assertFalse(child.schemaAvailable());
            } finally {
                execute(session.getConnection(),"DROP TABLE learning_question_criteria"); execute(session.getConnection(),"RENAME TABLE criteria_correct_schema TO learning_question_criteria");
            }
        }
    }

    private SqlSessionTemplate feedbackSql() throws Exception {
        Configuration config = new Configuration(); config.setMapUnderscoreToCamelCase(true);
        String resource="mapper/LearningFeedbackHistoryMapper.xml";
        try(var xml=Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml,config,resource,config.getSqlFragments()).parse();
        }
        config.setEnvironment(new Environment("feedback-spring-it",new SpringManagedTransactionFactory(),dataSource));
        return new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
    }

    private LearningFeedbackHistoryService history(LearningRecordService parent, LearningFeedbackService provider,
            LearningFeedbackHistoryMapper mapper) {
        return new LearningFeedbackHistoryService(parent,provider,mapper,new ObjectMapper(),true,Clock.systemDefaultZone());
    }

    private LearningRecordVO feedbackParent(LearningRecordService enabled) {
        var created=enabled.create(nodeId); enabled.saveAnswer(created.getId(),"身份验证不等同于资源授权");
        return enabled.reveal(created.getId());
    }

    private com.yansheng.aiknowledgebase.vo.LearningFeedbackVO feedbackResult(LearningRecordVO record) {
        String raw="""
            {"overall":"acceptable","summary":"原答与材料一致。","followUp":"","items":[
            {"criterionIndex":1,"status":"supported","answerQuote":"身份验证不等同于资源授权",
             "sourceQuote":"认证确认身份，授权确认资源权限。","reason":"区分了身份与权限。"}]}
            """;
        var result=LearningFeedbackProtocol.parse(new ObjectMapper(),raw,record);
        result.setRecordId(record.getId());result.setUserId(USER_A);result.setModel("fixture-model");
        result.setPromptVersion(LearningFeedbackProtocol.VERSION);result.setSourceState("current");return result;
    }

    @Test void savedFeedbackRoundTripsJsonAndCascadeRemovesOnlyItsParentChildren() throws Exception {
        var enabled=criteriaService(false); var parent=feedbackParent(enabled);
        var mapper=session.getMapper(LearningFeedbackHistoryMapper.class);
        assertTrue(mapper.schemaAvailable());
        String key="11111111-1111-4111-8111-111111111111",hash="a".repeat(64);
        assertEquals(1,mapper.claim(parent.getId(),USER_A,key,hash));
        assertEquals("PENDING",mapper.selectOwned(parent.getId(),USER_A).getState());
        assertEquals(0,mapper.setQuestioned(parent.getId(),USER_A,true));
        String raw=new ObjectMapper().writeValueAsString(feedbackResult(parent));
        assertEquals(0,mapper.complete(parent.getId(),USER_A,key,"b".repeat(64),raw));
        assertEquals(1,mapper.complete(parent.getId(),USER_A,key,hash,raw));
        assertEquals("acceptable",new ObjectMapper().readTree(mapper.selectOwned(parent.getId(),USER_A).getResultJson()).get("overall").asText());
        assertEquals(0,mapper.markUnknown(parent.getId(),USER_A,key),"Unknown acknowledgement cannot erase committed success");
        assertEquals(1,mapper.setQuestioned(parent.getId(),USER_A,true));
        assertTrue(mapper.selectOwned(parent.getId(),USER_A).getQuestioned());
        assertEquals(0,mapper.complete(parent.getId(),USER_A,key,hash,raw),"A completed result cannot be overwritten");
        enabled.delete(parent.getId());assertEquals(0,count("SELECT COUNT(*) FROM learning_feedback_history"));
        var another=feedbackParent(enabled);assertEquals(1,mapper.claim(another.getId(),USER_A,key,hash));
        execute(session.getConnection(),"DELETE FROM knowledge_file WHERE id=301");
        assertEquals(0,count("SELECT COUNT(*) FROM learning_feedback_history"));
        assertEquals(1,count("SELECT COUNT(*) FROM knowledge_file WHERE id=302"));
    }

    @Test void feedbackSqlRechecksCurrentKnowledgeOwnershipForEveryReadAndWrite() throws Exception {
        var parent=feedbackParent(criteriaService(false));var mapper=session.getMapper(LearningFeedbackHistoryMapper.class);
        String key="11111111-1111-4111-8111-111111111111",hash="a".repeat(64),raw=new ObjectMapper().writeValueAsString(feedbackResult(parent));
        assertEquals(0,mapper.claim(parent.getId(),USER_B,key,hash));
        assertEquals(1,mapper.claim(parent.getId(),USER_A,key,hash));
        assertNull(mapper.selectOwned(parent.getId(),USER_B));
        assertEquals(0,mapper.complete(parent.getId(),USER_B,key,hash,raw));
        assertEquals(0,mapper.markUnknown(parent.getId(),USER_B,key));
        execute(session.getConnection(),"UPDATE knowledge SET user_id=102 WHERE id=201");session.clearCache();
        assertNull(mapper.selectOwned(parent.getId(),USER_A));
        assertEquals(0,mapper.complete(parent.getId(),USER_A,key,hash,raw));
        assertEquals(0,mapper.markUnknown(parent.getId(),USER_A,key));
        assertEquals(0,mapper.setQuestioned(parent.getId(),USER_A,true));
        assertEquals(1,count("SELECT COUNT(*) FROM learning_feedback_history WHERE state='PENDING'"));
    }

    @Test void concurrentFeedbackServicesCommitOneClaimBeforeProviderAndRestartOnlyReads() throws Exception {
        var enabled=criteriaService(false);var parent=feedbackParent(enabled);
        var mapper=feedbackSql().getMapper(LearningFeedbackHistoryMapper.class);
        var provider=mock(LearningFeedbackService.class);when(provider.available()).thenReturn(true);
        when(provider.validateForGeneration(parent.getId())).thenReturn(parent);
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        when(provider.generatePrepared(any())).thenAnswer(call->{
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            // A distinct connection must see the reservation before any provider computation.
            try(var connection=dataSource.getConnection();var query=connection.createStatement();var rows=query.executeQuery("SELECT state FROM learning_feedback_history WHERE record_id="+parent.getId())) {
                assertTrue(rows.next());assertEquals("PENDING",rows.getString(1));
            }
            entered.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));return feedbackResult(parent);
        });
        var workers=Executors.newFixedThreadPool(2);CyclicBarrier barrier=new CyclicBarrier(2);
        try {
            Callable<com.yansheng.aiknowledgebase.vo.SavedLearningFeedbackVO> request=()->{
                user(USER_A);try{barrier.await(5,TimeUnit.SECONDS);return history(enabled,provider,mapper).start(parent.getId(),java.util.UUID.randomUUID().toString());}
                finally{UserContext.remove();}
            };
            var first=workers.submit(request);var second=workers.submit(request);
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            // Keep the winner in flight; the loser must return the committed canonical task.
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while(!first.isDone()&&!second.isDone()&&System.nanoTime()<deadline)Thread.sleep(10);
            assertTrue(first.isDone()||second.isDone());
            var pending=(first.isDone()?first:second).get();assertEquals("PENDING",pending.state());
            release.countDown();var a=first.get(5,TimeUnit.SECONDS);var b=second.get(5,TimeUnit.SECONDS);
            assertEquals(a.requestId(),b.requestId());verify(provider,times(1)).generatePrepared(any());
        } finally{release.countDown();workers.shutdownNow();assertTrue(workers.awaitTermination(10,TimeUnit.SECONDS));}
        var restarted=history(enabled,provider,feedbackSql().getMapper(LearningFeedbackHistoryMapper.class));
        assertEquals("SUCCEEDED",restarted.get(parent.getId()).state());
        assertEquals("SUCCEEDED",restarted.start(parent.getId(),java.util.UUID.randomUUID().toString()).state());
        assertTrue(restarted.questioned(parent.getId(),true).questioned());
        assertTrue(history(enabled,provider,mapper).get(parent.getId()).questioned());
        update(session.getConnection(),"UPDATE knowledge_chunk SET content=? WHERE id=401","更新后的正文");
        assertEquals("changed",restarted.get(parent.getId()).feedback().getSourceState());
        verify(provider,times(1)).generatePrepared(any());
    }

    @Test void restartedOldPendingFeedbackNeverReclaimsAndCanStillReceiveOriginalCompletion() throws Exception {
        var enabled=criteriaService(false);var parent=feedbackParent(enabled);
        var mapper=feedbackSql().getMapper(LearningFeedbackHistoryMapper.class);
        var provider=mock(LearningFeedbackService.class);when(provider.available()).thenReturn(true);
        when(provider.validateForGeneration(parent.getId())).thenReturn(parent);
        when(provider.generatePrepared(any())).thenThrow(new IllegalStateException("controlled provider outcome"));
        var active=history(enabled,provider,mapper);var unknown=active.start(parent.getId(),java.util.UUID.randomUUID().toString());
        assertEquals("UNKNOWN",unknown.state());
        update(session.getConnection(),"UPDATE learning_feedback_history SET state='PENDING',completed_at=NULL,created_at=? WHERE record_id=?",LocalDateTime.now().minusMinutes(16),parent.getId());
        var restarted=history(enabled,provider,mapper);assertEquals("UNKNOWN",restarted.get(parent.getId()).state());
        assertEquals("UNKNOWN",restarted.start(parent.getId(),java.util.UUID.randomUUID().toString()).state());
        var row=mapper.selectOwned(parent.getId(),USER_A);assertEquals("PENDING",row.getState());
        assertEquals(1,mapper.complete(parent.getId(),USER_A,row.getRequestId(),row.getInputHash(),new ObjectMapper().writeValueAsString(feedbackResult(parent))));
        assertEquals("SUCCEEDED",restarted.get(parent.getId()).state());verify(provider,times(1)).generatePrepared(any());
    }

    @Test void feedbackReadinessRejectsAlteredHashCollationAndMissingCascade() throws Exception {
        var mapper=session.getMapper(LearningFeedbackHistoryMapper.class);assertTrue(mapper.schemaAvailable());
        execute(session.getConnection(),"ALTER TABLE learning_feedback_history MODIFY input_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL");
        try{session.clearCache();assertFalse(mapper.schemaAvailable());}
        finally{execute(session.getConnection(),"ALTER TABLE learning_feedback_history MODIFY input_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL");}
        execute(session.getConnection(),"ALTER TABLE learning_feedback_history DROP FOREIGN KEY fk_learning_feedback_record");
        try{session.clearCache();assertFalse(mapper.schemaAvailable());}
        finally{execute(session.getConnection(),"ALTER TABLE learning_feedback_history ADD CONSTRAINT fk_learning_feedback_record FOREIGN KEY(record_id) REFERENCES learning_record(id) ON DELETE CASCADE");}
        session.clearCache();assertTrue(mapper.schemaAvailable());
    }

    private static OutlineIndexServiceImpl outlineService(SqlSession sql) {
        return new OutlineIndexServiceImpl(sql.getMapper(OutlineMapper.class), sql.getMapper(ChunkMapper.class),
                sql.getMapper(FileMapper.class), sql.getMapper(KnowledgeMapper.class), mock(OssService.class),
                mock(org.springframework.transaction.PlatformTransactionManager.class));
    }

    private Integer concurrentSqlAnswer(CyclicBarrier barrier, Long id, String answer) throws Exception {
        try (SqlSession separate = sessions.openSession(true)) {
            barrier.await(5, TimeUnit.SECONDS);
            return separate.getMapper(LearningRecordMapper.class).saveAnswer(id, USER_A, answer);
        }
    }

    private static void user(long id) {
        UserEntity user = new UserEntity(); user.setId(id);
        user.setUsername(id == USER_A ? "learning-it-a" : "learning-it-b"); UserContext.set(user);
    }

    private int count(String sql) throws Exception {
        try (var query = session.getConnection().createStatement(); ResultSet result = query.executeQuery(sql)) {
            assertTrue(result.next()); return result.getInt(1);
        }
    }

    private static void execute(Connection connection, String sql) throws Exception {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }

    private static void update(Connection connection, String sql, Object... values) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            statement.executeUpdate();
        }
    }

    private static List<String> fixtureDdl() {
        return List.of(
                "CREATE TABLE IF NOT EXISTS `user` (id BIGINT PRIMARY KEY, username VARCHAR(50) NOT NULL UNIQUE, password VARCHAR(100) NOT NULL, nickname VARCHAR(50), role VARCHAR(20) NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                "CREATE TABLE IF NOT EXISTS knowledge (id BIGINT PRIMARY KEY, title VARCHAR(200),content TEXT,category VARCHAR(50),author VARCHAR(50),user_id BIGINT NOT NULL,create_time DATETIME DEFAULT CURRENT_TIMESTAMP,update_time DATETIME DEFAULT CURRENT_TIMESTAMP) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                "CREATE TABLE IF NOT EXISTS knowledge_file (id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,knowledge_id BIGINT NOT NULL,file_name VARCHAR(255),file_type VARCHAR(255),file_size BIGINT,file_url VARCHAR(500),status VARCHAR(20),error_msg TEXT,create_time DATETIME DEFAULT CURRENT_TIMESTAMP,update_time DATETIME DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(knowledge_id) REFERENCES knowledge(id) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                "CREATE TABLE IF NOT EXISTS knowledge_chunk (id BIGINT PRIMARY KEY,file_id BIGINT NOT NULL,chunk_index INT NOT NULL,content TEXT,content_length INT,create_time DATETIME DEFAULT CURRENT_TIMESTAMP,update_time DATETIME DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(file_id) REFERENCES knowledge_file(id) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                "CREATE TABLE IF NOT EXISTS knowledge_outline_node (id BIGINT AUTO_INCREMENT PRIMARY KEY,file_id BIGINT NOT NULL,parent_id BIGINT NULL,node_index INT NOT NULL,level INT NOT NULL,title VARCHAR(500) NOT NULL,heading_path VARCHAR(1000) NOT NULL,source_start_offset INT NOT NULL,source_end_offset INT NOT NULL,create_time DATETIME DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(file_id) REFERENCES knowledge_file(id) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                "CREATE TABLE IF NOT EXISTS knowledge_outline_chunk (id BIGINT AUTO_INCREMENT PRIMARY KEY,node_id BIGINT NOT NULL,chunk_id BIGINT NOT NULL,chunk_index INT NOT NULL,create_time DATETIME DEFAULT CURRENT_TIMESTAMP,UNIQUE KEY(node_id,chunk_id),FOREIGN KEY(node_id) REFERENCES knowledge_outline_node(id) ON DELETE CASCADE,FOREIGN KEY(chunk_id) REFERENCES knowledge_chunk(id) ON DELETE CASCADE) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
    }
}
