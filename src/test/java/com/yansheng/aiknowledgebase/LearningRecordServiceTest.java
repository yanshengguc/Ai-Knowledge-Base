package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.service.LearningRecordService;
import com.yansheng.aiknowledgebase.service.LearningCriteriaService;
import com.yansheng.aiknowledgebase.service.LearningSelfCheckService;
import com.yansheng.aiknowledgebase.service.OutlineIndexService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import com.yansheng.aiknowledgebase.vo.LearningSelfCheckVO;
import com.yansheng.aiknowledgebase.vo.OutlineNodeDetailVO;
import com.yansheng.aiknowledgebase.vo.OutlineSourceChunkVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Pure service boundaries: database/network collaborators mocked, serialization/hash logic real. */
class LearningRecordServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private LearningRecordMapper records;
    private LearningSelfCheckService questions;
    private OutlineIndexService outlines;
    private ChunkMapper chunks;
    private LearningRecordService service;
    private LearningRecordEntity stored;
    private OutlineNodeDetailVO node;
    private SearchResult source;

    @BeforeEach
    void setUp() {
        records = mock(LearningRecordMapper.class);
        questions = mock(LearningSelfCheckService.class);
        outlines = mock(OutlineIndexService.class);
        chunks = mock(ChunkMapper.class);
        service = new LearningRecordService(records, questions, outlines, chunks, json, true, "configured-model", mock(LearningCriteriaService.class));
        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("learner");
        UserContext.set(user);
        when(records.schemaAvailable()).thenReturn(true);
        node = new OutlineNodeDetailVO();
        node.setId(7L);
        node.setFileId(9L);
        node.setTitle("章节");
        OutlineSourceChunkVO ref = new OutlineSourceChunkVO();
        ref.setChunkId(11L);
        ref.setChunkIndex(0);
        node.setSourceChunks(List.of(ref));
        when(outlines.getNodeDetail(7L)).thenReturn(node);
        source = new SearchResult(9L, 11L, "abc", null);
        source.setChunkIndex(0);
        when(chunks.selectSearchResultsByIds(5L, List.of(11L))).thenAnswer(call -> List.of(source));
        LearningSelfCheckVO question = new LearningSelfCheckVO();
        question.setNodeId(7L);
        question.setFileId(9L);
        question.setTitle("章节");
        question.setQuestion("解释本节概念？");
        question.setReferenceAnswer("参考解释");
        question.setSources(List.of(source));
        when(questions.generate(7L)).thenReturn(question);
        when(records.insert(any())).thenAnswer(call -> {
            stored = call.getArgument(0);
            stored.setId(42L);
            return 1;
        });
        when(records.selectById(42L, 5L)).thenAnswer(call -> stored);
        when(records.saveAnswer(eq(42L), eq(5L), anyString())).thenAnswer(call -> {
            if (stored == null || stored.getAnswer() != null) return 0;
            stored.setAnswer(call.getArgument(2));
            stored.setAnsweredAfterReveal(stored.getReferenceRevealed());
            stored.setAnsweredAt(LocalDateTime.of(2026, 10, 7, 8, 0));
            return 1;
        });
        when(records.reveal(42L, 5L)).thenAnswer(call -> {
            stored.setReferenceRevealed(true);
            return 1;
        });
    }

    @AfterEach
    void cleanup() { UserContext.remove(); }

    @Test
    void parsedMapperBindsOwnerOnEveryRecordOperationAndUsesAtomicFirstAnswer() throws Exception {
        Configuration configuration = new Configuration();
        try (var xml = Resources.getResourceAsStream("mapper/LearningRecordMapper.xml")) {
            new XMLMapperBuilder(xml, configuration, "mapper/LearningRecordMapper.xml", configuration.getSqlFragments()).parse();
        }
        Map<String, Object> parameters = Map.of("id", 42L, "userId", 5L, "fileId", 9L, "answer", "original");
        for (String operation : List.of("selectById", "selectRecent", "saveAnswer", "reveal", "delete")) {
            var bound = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.LearningRecordMapper." + operation)
                    .getBoundSql(parameters);
            String sql = bound.getSql().replaceAll("\\s+", " ").trim();
            assertTrue(sql.contains("JOIN knowledge_file f ON f.id = r.file_id"));
            assertTrue(sql.contains("JOIN knowledge k ON k.id = f.knowledge_id"));
            assertTrue(sql.contains("r.user_id = ? AND k.user_id = ?"), operation + " missing owner guards");
            assertEquals(2, bound.getParameterMappings().stream().filter(p -> p.getProperty().equals("userId")).count());
            if (operation.equals("saveAnswer")) {
                assertTrue(sql.contains("r.answer IS NULL"));
                assertTrue(sql.contains("r.answered_after_reveal = r.reference_revealed"));
            }
            if (operation.equals("selectRecent")) assertTrue(sql.endsWith("LIMIT 20"));
        }
        LearningRecordEntity draft = new LearningRecordEntity(); draft.setUserId(5L); draft.setFileId(9L);
        String insert = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.LearningRecordMapper.insert")
                .getBoundSql(Map.of("record", draft)).getSql().replaceAll("\\s+", " ");
        assertTrue(insert.contains("WHERE f.id = ? AND k.user_id = ?"));
    }

    @Test
    void disabledFeatureDoesNotQuerySchemaOrGenerate() {
        LearningRecordService disabled = new LearningRecordService(records, questions, outlines, chunks, json, false, "model", mock(LearningCriteriaService.class));
        assertFalse(disabled.status().isEnabled());
        assertFalse(disabled.status().isAvailable());
        assertThrows(BusinessException.class, () -> disabled.create(7L));
        verifyNoInteractions(records, questions);
    }

    @Test
    void missingSchemaMakesEnabledFeatureUnavailableBeforeModel() {
        when(records.schemaAvailable()).thenReturn(false);
        assertTrue(service.status().isEnabled());
        assertFalse(service.status().isAvailable());
        assertThrows(BusinessException.class, () -> service.create(7L));
        verifyNoInteractions(questions);
    }

    @Test
    void schemaFailureIsUnavailableRatherThanSuccessfulSave() {
        when(records.schemaAvailable()).thenThrow(new DataAccessResourceFailureException("offline"));
        assertFalse(service.status().isAvailable());
        assertThrows(BusinessException.class, () -> service.create(7L));
        verifyNoInteractions(questions);
    }

    @Test
    void missingCriteriaSchemaStopsBeforePaidGenerationButDoesNotDisableOldReads() {
        var mapper = mock(com.yansheng.aiknowledgebase.mapper.LearningCriteriaMapper.class);
        var criteria = new LearningCriteriaService(mapper, records, mock(org.springframework.transaction.PlatformTransactionManager.class), json, true);
        var enabled = new LearningRecordService(records, questions, outlines, chunks, json, true, "model", criteria);
        assertTrue(enabled.status().isAvailable());
        assertThrows(BusinessException.class, () -> enabled.create(7L));
        verifyNoInteractions(questions);
    }

    @Test
    void serverQuestionAndExactSourceSnapshotPersistBeforeReturningRecord() throws Exception {
        LearningRecordVO result = service.create(7L);
        assertNotNull(result, "Server must return a saved question, not an unsaved placeholder");
        assertEquals(42L, result.getId());
        assertEquals(5L, result.getUserId());
        assertEquals("解释本节概念？", result.getQuestion());
        assertNull(result.getAnswer());
        assertNull(result.getReferenceAnswer());
        assertFalse(result.isReferenceRevealed());
        assertNull(result.getAnsweredAfterReveal());
        assertEquals("current", result.getSourceState());
        assertEquals("abc", result.getSources().get(0).getContent());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result.getSources().get(0).getHash());
        JsonNode saved = json.readTree(stored.getSourcesSnapshot());
        assertEquals(11L, saved.get(0).get("chunkId").asLong());
        assertEquals("abc", saved.get(0).get("content").asText());
        assertEquals("参考解释", stored.getReferenceAnswer());
        assertEquals("configured-model", stored.getGenerationModel());
        assertNotNull(stored.getPromptVersion());
        assertNotNull(stored.getGeneratedAt());
    }

    @Test
    void sourceChangedDuringModelCallPreventsSavingQuestion() {
        when(questions.generate(7L)).thenAnswer(call -> {
            LearningSelfCheckVO question = new LearningSelfCheckVO();
            question.setNodeId(7L); question.setFileId(9L); question.setTitle("章节");
            question.setQuestion("旧问题"); question.setReferenceAnswer("旧解释");
            SearchResult old = new SearchResult(9L, 11L, "old content", null); old.setChunkIndex(0);
            question.setSources(List.of(old));
            return question;
        });
        assertThrows(BusinessException.class, () -> service.create(7L));
        verify(records, never()).insert(any());
    }

    @Test
    void sourceIndexChangedDuringGenerationPreventsSave() {
        source.setChunkIndex(1);
        when(chunks.selectSearchResultsByIds(5L, List.of(11L))).thenReturn(List.of(
                new SearchResult(9L, 11L, "abc", null)));
        assertThrows(BusinessException.class, () -> service.create(7L));
        verify(records, never()).insert(any());
    }

    @Test
    void databaseFailureDoesNotPretendRecordWasSaved() {
        doThrow(new DataAccessResourceFailureException("offline")).when(records).insert(any());
        assertThrows(BusinessException.class, () -> service.create(7L));
    }

    @Test
    void removedOwnershipAtInsertDoesNotReturnFakeRecord() {
        doReturn(0).when(records).insert(any());
        assertThrows(BusinessException.class, () -> service.create(7L));
    }

    @Test
    void answerStoresExactTextAndKeepsReferenceHidden() {
        service.create(7L);
        LearningRecordVO result = service.saveAnswer(42L, "  原始回答\n末尾空格  ");
        assertEquals("  原始回答\n末尾空格  ", result.getAnswer());
        assertFalse(result.getAnsweredAfterReveal());
        assertNull(result.getReferenceAnswer());
        assertNotNull(result.getAnsweredAt());
    }

    @Test
    void sameAnswerRetryIsIdempotentAndDifferentAnswerCannotOverwrite() {
        service.create(7L);
        service.saveAnswer(42L, "first");
        assertEquals("first", service.saveAnswer(42L, "first").getAnswer());
        assertThrows(BusinessException.class, () -> service.saveAnswer(42L, "second"));
        assertEquals("first", stored.getAnswer());
    }

    @Test
    void atomicUpdateRaceWithSameAnswerIsIdempotent() {
        service.create(7L);
        doAnswer(call -> {
            stored.setAnswer("first"); stored.setAnsweredAfterReveal(false);
            return 0;
        }).when(records).saveAnswer(42L, 5L, "first");
        assertEquals("first", service.saveAnswer(42L, "first").getAnswer());
    }

    @Test
    void atomicUpdateRaceWithDifferentAnswerDoesNotOverwrite() {
        service.create(7L);
        doAnswer(call -> {
            stored.setAnswer("other concurrent answer");
            return 0;
        }).when(records).saveAnswer(42L, 5L, "first");
        assertThrows(BusinessException.class, () -> service.saveAnswer(42L, "first"));
        assertEquals("other concurrent answer", stored.getAnswer());
    }

    @Test
    void revealPersistsBeforeReturningExplanationAndLaterAnswerCapturesIt() {
        service.create(7L);
        assertNull(service.get(42L).getReferenceAnswer());
        assertEquals("参考解释", service.reveal(42L).getReferenceAnswer());
        assertTrue(stored.getReferenceRevealed());
        assertEquals("参考解释", service.get(42L).getReferenceAnswer());
        assertTrue(service.saveAnswer(42L, "看过后的回答").getAnsweredAfterReveal());
    }

    @Test
    void revealingAfterAnswerDoesNotRewriteOriginalAnswerConditions() {
        service.create(7L);
        service.saveAnswer(42L, "first");
        service.reveal(42L);
        assertFalse(service.get(42L).getAnsweredAfterReveal());
    }

    @Test
    void sourceChangesOrOutlineRebuildKeepHistoricalSnapshotAndMarkChanged() {
        service.create(7L);
        when(outlines.getNodeDetail(7L)).thenThrow(new BusinessException("节点不存在"));
        LearningRecordVO result = service.get(42L);
        assertEquals("changed", result.getSourceState());
        assertEquals("abc", result.getSources().get(0).getContent());
        assertEquals("changed", service.saveAnswer(42L, "旧资料的回答").getSourceState());
    }

    @Test
    void corruptSnapshotFailsClosedRatherThanShowingUnverifiedSources() {
        service.create(7L);
        stored.setSourcesSnapshot("not JSON");
        assertThrows(BusinessException.class, () -> service.get(42L));
    }

    @Test
    void anotherUserCannotReadAnswerRevealOrDeleteRecord() {
        service.create(7L);
        UserEntity other = new UserEntity(); other.setId(8L); other.setUsername("other"); UserContext.set(other);
        assertThrows(BusinessException.class, () -> service.get(42L));
        assertThrows(BusinessException.class, () -> service.saveAnswer(42L, "answer"));
        assertThrows(BusinessException.class, () -> service.reveal(42L));
        assertThrows(BusinessException.class, () -> service.delete(42L));
        assertNull(stored.getAnswer());
        assertFalse(stored.getReferenceRevealed());
    }

    @Test
    void missingIdentityDoesNotAccessRecordsOrModel() {
        UserContext.remove();
        assertThrows(BusinessException.class, () -> service.create(7L));
        assertThrows(BusinessException.class, () -> service.get(42L));
        verifyNoInteractions(records, questions);
    }

    @Test
    void blankAndOversizedAnswersRejectBeforeMutation() {
        service.create(7L);
        for (String invalid : List.of("", "  \n", "字".repeat(4001))) {
            assertThrows(BusinessException.class, () -> service.saveAnswer(42L, invalid));
        }
        assertThrows(BusinessException.class, () -> service.saveAnswer(42L, null));
        assertNull(stored.getAnswer());
    }

    @Test
    void listUsesOwnedLatestTwentyWithoutModelAndDeleteIsScoped() {
        service.create(7L);
        when(records.selectRecent(5L, 9L)).thenAnswer(call -> List.of(stored));
        assertEquals(42L, service.list(9L).get(0).getId());
        when(records.delete(42L, 5L)).thenReturn(1);
        assertDoesNotThrow(() -> service.delete(42L));
        verify(questions, times(1)).generate(7L);
        verify(records).delete(42L, 5L);
    }
}
