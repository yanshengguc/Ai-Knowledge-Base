package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.service.LearningAttemptService;
import com.yansheng.aiknowledgebase.service.LearningReviewService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LearningReviewServiceTest {
    private final LearningRecordMapper mapper = mock(LearningRecordMapper.class);
    private final LearningAttemptService attempts = mock(LearningAttemptService.class);
    private final LearningReviewService service = new LearningReviewService(attempts, mapper);
    @BeforeEach void login() {
        UserEntity user = new UserEntity(); user.setId(5L); user.setUsername("review-test"); UserContext.set(user);
    }
    @AfterEach void logout() { UserContext.remove(); }
    @Test void anonymousCannotReadQueueOrProbeSchema() {
        UserContext.remove();
        assertThrows(BusinessException.class, service::list);
        verifyNoInteractions(mapper, attempts);
    }
    @Test void incompatibleAttemptsPreventQueueRead() {
        when(attempts.available()).thenReturn(false);
        assertThrows(BusinessException.class, service::list);
        verifyNoInteractions(mapper);
    }
    @Test void availableEmptyQueueIsValid() {
        when(attempts.available()).thenReturn(true);
        when(mapper.selectDueReviews(5L)).thenReturn(List.of());
        assertEquals(List.of(), service.list());
        verify(mapper).selectDueReviews(5L);
    }
}
