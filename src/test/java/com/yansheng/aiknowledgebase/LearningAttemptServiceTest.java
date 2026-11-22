package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningAttemptMapper;
import com.yansheng.aiknowledgebase.service.LearningAttemptService;
import com.yansheng.aiknowledgebase.service.LearningRecordService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordStatusVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LearningAttemptServiceTest {
    private static final String KEY = "c223cf92-7587-4b97-af09-3220a6126ef8";
    private LearningRecordService records;
    private LearningAttemptMapper mapper;
    private LearningAttemptService service;
    private LearningRecordVO original;

    @BeforeEach void setup() {
        UserEntity user = new UserEntity(); user.setId(5L); user.setUsername("attempt-test"); UserContext.set(user);
        records = mock(LearningRecordService.class); mapper = mock(LearningAttemptMapper.class);
        service = new LearningAttemptService(records, mapper);
        when(records.status()).thenReturn(new LearningRecordStatusVO(true, true));
        when(mapper.schemaAvailable()).thenReturn(true);
        original = new LearningRecordVO(); original.setId(42L); original.setAnswer("首次原答");
        when(records.get(42L)).thenReturn(original);
    }
    @AfterEach void cleanup() { UserContext.remove(); }
    private LearningAnswerAttempt saved(String answer) {
        LearningAnswerAttempt item = new LearningAnswerAttempt(); item.setId(7L); item.setRecordId(42L);
        item.setRequestId(KEY); item.setAnswer(answer); item.setAnsweredAfterReveal(false); return item;
    }
    @Test void sameSubmissionReturnsStoredFactsWithoutInsertingOrChangingOriginal() {
        var stored = saved("  第二份\n原文  ");
        when(mapper.selectByRequest(42L,5L,KEY)).thenReturn(stored);
        assertSame(stored, service.save(42L, KEY.toUpperCase(), stored.getAnswer()));
        verify(mapper, never()).insert(any(), anyLong());
        verify(records, never()).saveAnswer(anyLong(), anyString());
        assertEquals("首次原答", original.getAnswer());
    }
    @Test void reusedSubmissionCannotReplaceDifferentAnswer() {
        when(mapper.selectByRequest(42L,5L,KEY)).thenReturn(saved("已保存"));
        assertThrows(BusinessException.class, () -> service.save(42L,KEY,"改写"));
        verify(mapper, never()).insert(any(), anyLong());
    }
    @Test void mustSaveFirstAnswerBeforeRetrying() {
        original.setAnswer(null);
        assertThrows(BusinessException.class, () -> service.save(42L,KEY,"再次回答"));
        verify(mapper, never()).insert(any(), anyLong());
    }
    @Test void accessDeniedBeforeAttemptDataIsRead() {
        when(records.get(42L)).thenThrow(new BusinessException("无权访问"));
        assertThrows(BusinessException.class, () -> service.list(42L));
        verify(mapper, never()).selectRecent(anyLong(), anyLong());
    }
    @Test void invalidInputsDoNotInsert() {
        for (String key : List.of("", "not-a-uuid", "1-1-1-1-1"))
            assertThrows(BusinessException.class, () -> service.save(42L,key,"答案"));
        for (String answer : List.of("", " \n", "x".repeat(4001)))
            assertThrows(BusinessException.class, () -> service.save(42L,KEY,answer));
        verify(mapper, never()).insert(any(), anyLong());
    }
    @Test void missingSchemaDisablesOnlyAttempts() {
        when(mapper.schemaAvailable()).thenThrow(new DataAccessResourceFailureException("fixture"));
        assertFalse(service.available());
        assertTrue(records.status().isAvailable());
        assertThrows(BusinessException.class, () -> service.save(42L,KEY,"答案"));
    }
    @Test void racingExactSubmissionRecoversSameResult() {
        var stored = saved("同一次请求");
        when(mapper.selectByRequest(42L,5L,KEY)).thenReturn(null,stored);
        when(mapper.insert(any(),eq(5L))).thenThrow(new DuplicateKeyException("fixture race"));
        assertSame(stored, service.save(42L,KEY,stored.getAnswer()));
    }
    @Test void storageFailureIsNotReportedAsSaved() {
        when(mapper.insert(any(),eq(5L))).thenThrow(new DataAccessResourceFailureException("fixture"));
        assertThrows(BusinessException.class, () -> service.save(42L,KEY,"答案"));
    }
    @Test void anonymousCallerCannotDiscoverAvailability() {
        UserContext.remove();
        assertThrows(BusinessException.class, service::available);
        verifyNoInteractions(records,mapper);
    }
}
