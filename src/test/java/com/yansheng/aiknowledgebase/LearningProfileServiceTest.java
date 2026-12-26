package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningProfileMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.service.LearningProfileService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningProfileVO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LearningProfileServiceTest {
    private LearningProfileMapper profileMapper;
    private LearningRecordMapper recordMapper;
    private LearningReviewScheduleMapper scheduleMapper;
    private LearningProfileService service;

    @BeforeEach
    void setUp() {
        profileMapper = mock(LearningProfileMapper.class);
        recordMapper = mock(LearningRecordMapper.class);
        scheduleMapper = mock(LearningReviewScheduleMapper.class);
        service = new LearningProfileService(profileMapper, recordMapper, scheduleMapper);

        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("profile-tester");
        UserContext.set(user);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static LearningProfileVO.BookStatVO ownedBook(long id, String title, String category) {
        LearningProfileVO.BookStatVO book = new LearningProfileVO.BookStatVO();
        book.setKnowledgeId(id);
        book.setTitle(title);
        book.setCategory(category);
        return book;
    }

    private static LearningProfileVO.BookStatVO recordStat(long knowledgeId, int total, int answered, int mastered, int due, int weak) {
        LearningProfileVO.BookStatVO stat = new LearningProfileVO.BookStatVO();
        stat.setKnowledgeId(knowledgeId);
        stat.setRecordCount(total);
        stat.setAnsweredCount(answered);
        stat.setMasteredCount(mastered);
        stat.setDueCount(due);
        stat.setWeakCount(weak);
        return stat;
    }

    @Test
    void anonymousUserIsRejectedWithoutTouchingMappers() {
        UserContext.remove();
        BusinessException ex = assertThrows(BusinessException.class, () -> service.profile());
        assertEquals("请先登录", ex.getMessage());
        verifyNoInteractions(profileMapper, recordMapper, scheduleMapper);
    }

    @Test
    void aggregatesFullProfileWithBooksCategoriesAndTopWeakChapters() {
        when(profileMapper.selectOwnedBooks(5L)).thenReturn(List.of(
                ownedBook(10L, "Java 并发", "后端"),
                ownedBook(11L, "MySQL 索引", "后端"),
                ownedBook(12L, "读书笔记", "   ")
        ));
        when(recordMapper.schemaAvailable()).thenReturn(true);
        when(profileMapper.attemptSchemaAvailable()).thenReturn(true);
        when(scheduleMapper.schemaAvailable()).thenReturn(true);
        when(profileMapper.selectBookRecordStats(5L, true, true)).thenReturn(List.of(
                recordStat(10L, 3, 3, 2, 1, 1),
                recordStat(11L, 4, 3, 1, 1, 2)
        ));

        LearningProfileVO.WeakChapterVO weak1 = new LearningProfileVO.WeakChapterVO();
        weak1.setRecordId(101L);
        weak1.setKnowledgeId(10L);
        weak1.setKnowledgeTitle("Java 并发");
        weak1.setFileId(1001L);
        weak1.setFileName("jmm.md");
        weak1.setNodeId(5001L);
        weak1.setChapterTitle("volatile 语义");
        weak1.setQuestion("volatile 能保证原子性吗？");
        weak1.setReason("due");
        weak1.setEaseFactor(new BigDecimal("2.30"));
        weak1.setIntervalDays(1);
        weak1.setLastRating("again");
        weak1.setDueAt(LocalDateTime.of(2026, 12, 23, 9, 0));

        LearningProfileVO.WeakChapterVO weak2 = new LearningProfileVO.WeakChapterVO();
        weak2.setRecordId(102L);
        weak2.setKnowledgeId(11L);
        weak2.setReason("rating_hard");
        when(profileMapper.selectWeakChapters(5L, true, true)).thenReturn(List.of(weak1, weak2));

        LearningProfileVO vo = service.profile();
        assertTrue(vo.isRecordsAvailable());
        assertTrue(vo.isScheduleEnabled());
        assertEquals(3, vo.getTotalBooks());
        assertEquals(7, vo.getTotalRecords());
        assertEquals(6, vo.getAnsweredCount());
        assertEquals(3, vo.getMasteredCount());
        assertEquals(2, vo.getDueCount());
        assertEquals(3, vo.getWeakCount());
        assertEquals(42.9, vo.getOverallMasteryRate());

        assertEquals(3, vo.getBooks().size());
        assertEquals(66.7, vo.getBooks().get(0).getMasteryRate());
        assertEquals(25.0, vo.getBooks().get(1).getMasteryRate());
        assertEquals(0.0, vo.getBooks().get(2).getMasteryRate());

        assertEquals(2, vo.getCategories().size());
        LearningProfileVO.CategoryStatVO backendCat = vo.getCategories().get(0);
        assertEquals("后端", backendCat.getCategory());
        assertEquals(2, backendCat.getBookCount());
        assertEquals(7, backendCat.getRecordCount());
        assertEquals(3, backendCat.getMasteredCount());
        assertEquals(2, backendCat.getDueCount());
        assertEquals(3, backendCat.getWeakCount());
        assertEquals(42.9, backendCat.getMasteryRate());

        LearningProfileVO.CategoryStatVO uncategorized = vo.getCategories().get(1);
        assertEquals("未分类", uncategorized.getCategory());
        assertEquals(1, uncategorized.getBookCount());
        assertEquals(0.0, uncategorized.getMasteryRate());

        assertEquals(2, vo.getWeakChapters().size());
        assertEquals("due", vo.getWeakChapters().get(0).getReason());
        assertEquals(5001L, vo.getWeakChapters().get(0).getNodeId());
    }

    @Test
    void missingLearningRecordTableDegradesWithoutQueryingLearningTables() {
        when(profileMapper.selectOwnedBooks(5L)).thenReturn(List.of(
                ownedBook(10L, "系统设计", null)
        ));
        when(recordMapper.schemaAvailable()).thenReturn(false);

        LearningProfileVO vo = service.profile();
        assertFalse(vo.isRecordsAvailable());
        assertFalse(vo.isScheduleEnabled());
        assertEquals(1, vo.getTotalBooks());
        assertEquals(0, vo.getTotalRecords());
        assertEquals(0.0, vo.getOverallMasteryRate());
        assertEquals(1, vo.getBooks().size());
        assertEquals(1, vo.getCategories().size());
        assertEquals("未分类", vo.getCategories().get(0).getCategory());
        assertTrue(vo.getWeakChapters().isEmpty());

        verify(profileMapper, never()).attemptSchemaAvailable();
        verify(scheduleMapper, never()).schemaAvailable();
        verify(profileMapper, never()).selectBookRecordStats(anyLong(), anyBoolean(), anyBoolean());
        verify(profileMapper, never()).selectWeakChapters(anyLong(), anyBoolean(), anyBoolean());
    }

    @Test
    void missingAttemptOrScheduleTableDegradesDynamically() {
        when(profileMapper.selectOwnedBooks(5L)).thenReturn(List.of(ownedBook(10L, "JVM", "Java")));
        when(recordMapper.schemaAvailable()).thenReturn(true);
        when(profileMapper.attemptSchemaAvailable()).thenReturn(false);
        when(scheduleMapper.schemaAvailable()).thenThrow(new DataAccessResourceFailureException("schedule missing"));
        when(profileMapper.selectBookRecordStats(5L, false, false)).thenReturn(List.of(
                recordStat(10L, 2, 2, 1, 0, 1)
        ));
        when(profileMapper.selectWeakChapters(5L, false, false)).thenReturn(List.of());

        LearningProfileVO vo = service.profile();
        assertTrue(vo.isRecordsAvailable());
        assertFalse(vo.isScheduleEnabled());
        assertEquals(50.0, vo.getOverallMasteryRate());
        verify(profileMapper).selectBookRecordStats(5L, false, false);
        verify(profileMapper).selectWeakChapters(5L, false, false);
    }

    @Test
    void dataAccessExceptionOnAggregationDegradesGracefullyWithout500() {
        when(profileMapper.selectOwnedBooks(5L)).thenReturn(List.of(ownedBook(10L, "Linux", "运维")));
        when(recordMapper.schemaAvailable()).thenReturn(true);
        when(profileMapper.attemptSchemaAvailable()).thenReturn(true);
        when(scheduleMapper.schemaAvailable()).thenReturn(true);
        when(profileMapper.selectBookRecordStats(5L, true, true))
                .thenThrow(new DataAccessResourceFailureException("query failed"));

        LearningProfileVO vo = service.profile();
        assertFalse(vo.isRecordsAvailable());
        assertFalse(vo.isScheduleEnabled());
        assertEquals(1, vo.getTotalBooks());
        assertEquals(0, vo.getTotalRecords());
        assertEquals(1, vo.getCategories().size());
        assertTrue(vo.getWeakChapters().isEmpty());
    }

    @Test
    void parsedProfileMapperEnforcesOwnershipAndDynamicTableGuards() throws Exception {
        Configuration configuration = new Configuration();
        try (var xml = Resources.getResourceAsStream("mapper/LearningProfileMapper.xml")) {
            new XMLMapperBuilder(xml, configuration, "mapper/LearningProfileMapper.xml",
                    configuration.getSqlFragments()).parse();
        }
        String xmlSource = Files.readString(Path.of("src/main/resources/mapper/LearningProfileMapper.xml"));
        assertFalse(xmlSource.contains("${"), "LearningProfileMapper.xml must never use ${}");

        String booksSql = configuration.getMappedStatement(
                "com.yansheng.aiknowledgebase.mapper.LearningProfileMapper.selectOwnedBooks")
                .getBoundSql(Map.of("userId", 5L)).getSql().replaceAll("\\s+", " ");
        assertTrue(booksSql.contains("k.user_id = ?"), booksSql);

        for (boolean withAttempt : new boolean[]{false, true}) {
            for (boolean withSchedule : new boolean[]{false, true}) {
                Map<String, Object> params = Map.of("userId", 5L, "withAttempt", withAttempt, "withSchedule", withSchedule);
                for (String op : new String[]{"selectBookRecordStats", "selectWeakChapters"}) {
                    String sql = configuration.getMappedStatement(
                            "com.yansheng.aiknowledgebase.mapper.LearningProfileMapper." + op)
                            .getBoundSql(params).getSql().replaceAll("\\s+", " ");
                    assertTrue(sql.contains("k.user_id = ? AND kf.user_id = ? AND r.user_id = ?"), op + ": " + sql);
                    assertEquals(withAttempt, sql.contains("learning_answer_attempt"), op + " withAttempt=" + withAttempt);
                    assertEquals(withSchedule, sql.contains("LEFT JOIN learning_review_schedule s ON s.record_id = r.id"),
                            op + " withSchedule=" + withSchedule);
                }
            }
        }

        String weakSql = configuration.getMappedStatement(
                "com.yansheng.aiknowledgebase.mapper.LearningProfileMapper.selectWeakChapters")
                .getBoundSql(Map.of("userId", 5L, "withAttempt", true, "withSchedule", true))
                .getSql().replaceAll("\\s+", " ");
        assertTrue(weakSql.contains("'due'"), weakSql);
        assertTrue(weakSql.contains("'rating_again'"), weakSql);
        assertTrue(weakSql.contains("'rating_hard'"), weakSql);
        assertTrue(weakSql.contains("'low_ease'"), weakSql);
        assertTrue(weakSql.contains("'after_reveal'"), weakSql);
        assertTrue(weakSql.contains("LIMIT 8"), weakSql);
    }
}
