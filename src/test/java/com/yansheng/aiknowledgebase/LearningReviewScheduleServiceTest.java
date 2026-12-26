package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.LearningReviewController;
import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.entity.LearningReviewScheduleEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.service.LearningReviewScheduleService;
import com.yansheng.aiknowledgebase.service.LearningReviewService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningReviewScheduleVO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class LearningReviewScheduleServiceTest {
    private LearningReviewScheduleMapper scheduleMapper;
    private LearningRecordMapper recordMapper;
    private RateLimitService rateLimitService;
    private LearningReviewScheduleService service;

    @BeforeEach
    void setUp() {
        scheduleMapper = mock(LearningReviewScheduleMapper.class);
        recordMapper = mock(LearningRecordMapper.class);
        rateLimitService = mock(RateLimitService.class);
        service = new LearningReviewScheduleService(scheduleMapper, recordMapper);
        service.setRateLimitService(rateLimitService);

        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("sm2-tester");
        UserContext.set(user);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private LearningRecordEntity answeredRecord(long recordId) {
        LearningRecordEntity record = new LearningRecordEntity();
        record.setId(recordId);
        record.setUserId(5L);
        record.setAnswer("My first answer");
        record.setAnsweredAt(LocalDateTime.of(2026, 12, 20, 10, 0));
        return record;
    }

    @Test
    void sm2GoodProgressionAndMultiplier() {
        var r1 = LearningReviewScheduleService.computeNext(null, null, null, "good");
        assertEquals(new BigDecimal("2.50"), r1.easeFactor());
        assertEquals(1, r1.intervalDays());
        assertEquals(1, r1.repetitions());
        assertEquals("good", r1.rating());

        var r2 = LearningReviewScheduleService.computeNext(r1.easeFactor(), r1.intervalDays(), r1.repetitions(), "good");
        assertEquals(3, r2.intervalDays());
        assertEquals(2, r2.repetitions());

        var r3 = LearningReviewScheduleService.computeNext(r2.easeFactor(), r2.intervalDays(), r2.repetitions(), "good");
        assertEquals(7, r3.intervalDays());
        assertEquals(3, r3.repetitions());

        var r4 = LearningReviewScheduleService.computeNext(r3.easeFactor(), r3.intervalDays(), r3.repetitions(), "good");
        assertEquals(15, r4.intervalDays());
        assertEquals(4, r4.repetitions());

        var r5 = LearningReviewScheduleService.computeNext(r4.easeFactor(), r4.intervalDays(), r4.repetitions(), "good");
        assertEquals(38, r5.intervalDays());
        assertEquals(5, r5.repetitions());
        assertEquals(new BigDecimal("2.50"), r5.easeFactor());
    }

    @Test
    void sm2AgainHardEasyAndBounds() {
        var again = LearningReviewScheduleService.computeNext(
                new BigDecimal("2.50"), 15, 4, "  AGAIN ");
        assertEquals(0, again.repetitions());
        assertEquals(1, again.intervalDays());
        assertEquals(new BigDecimal("2.30"), again.easeFactor());
        assertEquals("again", again.rating());

        var minEaseAgain = LearningReviewScheduleService.computeNext(
                new BigDecimal("1.35"), 7, 3, "again");
        assertEquals(new BigDecimal("1.30"), minEaseAgain.easeFactor());

        var hardInitial = LearningReviewScheduleService.computeNext(null, null, null, "hard");
        assertEquals(1, hardInitial.repetitions());
        assertEquals(1, hardInitial.intervalDays());
        assertEquals(new BigDecimal("2.35"), hardInitial.easeFactor());

        var hardSubsequent = LearningReviewScheduleService.computeNext(
                new BigDecimal("1.40"), 10, 3, "hard");
        assertEquals(3, hardSubsequent.repetitions());
        assertEquals(12, hardSubsequent.intervalDays());
        assertEquals(new BigDecimal("1.30"), hardSubsequent.easeFactor());

        var easyInitial = LearningReviewScheduleService.computeNext(null, null, null, "Easy");
        assertEquals(1, easyInitial.repetitions());
        assertEquals(4, easyInitial.intervalDays());
        assertEquals(new BigDecimal("2.65"), easyInitial.easeFactor());

        var easyMaxEase = LearningReviewScheduleService.computeNext(
                new BigDecimal("2.95"), 10, 2, "easy");
        assertEquals(3, easyMaxEase.repetitions());
        assertEquals(38, easyMaxEase.intervalDays());
        assertEquals(new BigDecimal("3.00"), easyMaxEase.easeFactor());

        var maxIntervalGood = LearningReviewScheduleService.computeNext(
                new BigDecimal("3.00"), 200, 5, "good");
        assertEquals(365, maxIntervalGood.intervalDays());

        var maxIntervalEasy = LearningReviewScheduleService.computeNext(
                new BigDecimal("3.00"), 200, 5, "easy");
        assertEquals(365, maxIntervalEasy.intervalDays());
    }

    @Test
    void schemaUnavailableDegradesSafely() {
        when(scheduleMapper.schemaAvailable()).thenReturn(false);
        assertFalse(service.available());

        when(scheduleMapper.schemaAvailable()).thenThrow(new DataAccessResourceFailureException("table missing"));
        assertFalse(service.available());
        assertThrows(BusinessException.class, () -> service.rate(12L, "good"));
        verify(scheduleMapper, never()).upsertOwned(anyLong(), anyLong(), any(), anyInt(), anyInt(), anyString());
    }

    @Test
    void rateRejectsAnonymousInvalidInputsAndUnauthorizedRecords() {
        UserContext.remove();
        assertThrows(BusinessException.class, () -> service.rate(12L, "good"));
        verifyNoInteractions(scheduleMapper, recordMapper, rateLimitService);

        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("sm2-tester");
        UserContext.set(user);

        assertThrows(BusinessException.class, () -> service.rate(null, "good"));
        assertThrows(BusinessException.class, () -> service.rate(0L, "good"));
        assertThrows(BusinessException.class, () -> service.rate(-9L, "good"));
        assertThrows(BusinessException.class, () -> service.rate(12L, null));
        assertThrows(BusinessException.class, () -> service.rate(12L, "   "));
        assertThrows(BusinessException.class, () -> service.rate(12L, "excellent"));
        verifyNoInteractions(scheduleMapper, recordMapper, rateLimitService);

        when(scheduleMapper.schemaAvailable()).thenReturn(true);
        when(recordMapper.selectById(99L, 5L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.rate(99L, "good"));

        LearningRecordEntity unanswered = new LearningRecordEntity();
        unanswered.setId(100L);
        unanswered.setUserId(5L);
        when(recordMapper.selectById(100L, 5L)).thenReturn(unanswered);
        assertThrows(BusinessException.class, () -> service.rate(100L, "good"));

        verify(rateLimitService, times(2)).check(5L, "learning-review-rate", 20);
        verify(scheduleMapper, never()).upsertOwned(anyLong(), anyLong(), any(), anyInt(), anyInt(), anyString());
    }

    @Test
    void ratePersistsComputedScheduleAndReturnsVO() {
        when(scheduleMapper.schemaAvailable()).thenReturn(true);
        when(recordMapper.selectById(12L, 5L)).thenReturn(answeredRecord(12L));

        LearningReviewScheduleEntity prior = new LearningReviewScheduleEntity();
        prior.setRecordId(12L);
        prior.setEaseFactor(new BigDecimal("2.50"));
        prior.setIntervalDays(1);
        prior.setRepetitions(1);
        prior.setLastRating("good");

        LearningReviewScheduleEntity saved = new LearningReviewScheduleEntity();
        saved.setRecordId(12L);
        saved.setEaseFactor(new BigDecimal("2.50"));
        saved.setIntervalDays(3);
        saved.setRepetitions(2);
        saved.setLastRating("good");
        saved.setNextReviewAt(LocalDateTime.of(2026, 12, 26, 10, 0));
        saved.setUpdatedAt(LocalDateTime.of(2026, 12, 23, 10, 0));

        when(scheduleMapper.selectOwnedByRecord(12L, 5L)).thenReturn(prior, saved);
        when(scheduleMapper.upsertOwned(12L, 5L, new BigDecimal("2.50"), 3, 2, "good")).thenReturn(1);

        LearningReviewScheduleVO vo = service.rate(12L, " GOOD ");

        assertEquals(12L, vo.getRecordId());
        assertEquals(new BigDecimal("2.50"), vo.getEaseFactor());
        assertEquals(3, vo.getIntervalDays());
        assertEquals(2, vo.getRepetitions());
        assertEquals("good", vo.getLastRating());
        assertEquals(saved.getNextReviewAt(), vo.getNextReviewAt());
        verify(rateLimitService).check(5L, "learning-review-rate", 20);
        verify(scheduleMapper).upsertOwned(12L, 5L, new BigDecimal("2.50"), 3, 2, "good");
    }

    @Test
    void standaloneControllerValidatesAndDelegatesRateEndpoint() throws Exception {
        LearningReviewService reviewService = mock(LearningReviewService.class);
        LearningReviewScheduleService scheduleService = mock(LearningReviewScheduleService.class);
        LearningReviewController controller = new LearningReviewController(reviewService);
        controller.setScheduleService(scheduleService);
        MockMvc http = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        http.perform(post("/api/learning/review/12/rate"))
                .andExpect(jsonPath("$.code").value(500));
        http.perform(post("/api/learning/review/12/rate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"  \"}"))
                .andExpect(jsonPath("$.code").value(500));
        http.perform(post("/api/learning/review/0/rate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"good\"}"))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(scheduleService);

        UserContext.remove();
        http.perform(post("/api/learning/review/12/rate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"good\"}"))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(scheduleService);

        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("sm2-tester");
        UserContext.set(user);

        LearningReviewScheduleVO vo = new LearningReviewScheduleVO();
        vo.setRecordId(12L);
        vo.setEaseFactor(new BigDecimal("2.50"));
        vo.setIntervalDays(3);
        vo.setRepetitions(2);
        vo.setLastRating("good");
        when(scheduleService.rate(12L, "good")).thenReturn(vo);

        http.perform(post("/api/learning/review/12/rate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"good\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.recordId").value(12))
                .andExpect(jsonPath("$.data.intervalDays").value(3))
                .andExpect(jsonPath("$.data.repetitions").value(2))
                .andExpect(jsonPath("$.data.lastRating").value("good"));
        verify(scheduleService).rate(12L, "good");
    }

    @Test
    void parsedMappersEnforceOwnershipAndLeftJoinSchedule() throws Exception {
        Configuration configuration = new Configuration();
        try (var xml = Resources.getResourceAsStream("mapper/LearningRecordMapper.xml")) {
            new XMLMapperBuilder(xml, configuration, "mapper/LearningRecordMapper.xml", configuration.getSqlFragments()).parse();
        }
        try (var xml = Resources.getResourceAsStream("mapper/LearningReviewScheduleMapper.xml")) {
            new XMLMapperBuilder(xml, configuration, "mapper/LearningReviewScheduleMapper.xml", configuration.getSqlFragments()).parse();
        }

        Map<String, Object> recordParams = Map.of("userId", 5L);
        for (String op : new String[]{"selectDueReviewsWithSchedule", "selectQuestProgressWithScheduleByUser"}) {
            String sql = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.LearningRecordMapper." + op)
                    .getBoundSql(recordParams).getSql().replaceAll("\\s+", " ");
            assertTrue(sql.contains("LEFT JOIN learning_review_schedule s ON s.record_id = r.id"), op);
            assertTrue(sql.contains("r.user_id = ? AND k.user_id = ?"), op);
        }

        Map<String, Object> scheduleParams = Map.of(
                "recordId", 12L,
                "userId", 5L,
                "easeFactor", new BigDecimal("2.50"),
                "intervalDays", 3,
                "repetitions", 2,
                "lastRating", "good"
        );
        for (String op : new String[]{"selectOwnedByRecord", "upsertOwned"}) {
            String sql = configuration.getMappedStatement("com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper." + op)
                    .getBoundSql(scheduleParams).getSql().replaceAll("\\s+", " ");
            assertTrue(sql.contains("r.user_id = ? AND k.user_id = ?"), op);
        }
    }
}
