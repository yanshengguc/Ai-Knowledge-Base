package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.mapper.*;
import com.yansheng.aiknowledgebase.service.LearningCriteriaService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.dao.DataAccessResourceFailureException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LearningCriteriaServiceTest {
    private final LearningCriteriaMapper mapper=mock(LearningCriteriaMapper.class);
    private final LearningRecordMapper records=mock(LearningRecordMapper.class);
    private final LearningCriteriaService service=new LearningCriteriaService(mapper,records,mock(PlatformTransactionManager.class),new ObjectMapper(),true);
    private final LearningRecordEntity parent=new LearningRecordEntity();
    private final LearningRecordVO result=new LearningRecordVO();
    private final LearningSourceVO source=new LearningSourceVO();
    @BeforeEach void setup() {
        var user=new UserEntity(); user.setId(5L); user.setUsername("criteria-test"); UserContext.set(user);
        parent.setId(42L); parent.setUserId(5L); parent.setPromptVersion(LearningCriteriaService.PROMPT_VERSION);
        source.setChunkId(11L); source.setContent("授权检查资源归属。");
        when(mapper.schemaAvailable()).thenReturn(true);
        when(mapper.selectByRecord(42L,5L)).thenReturn("[{\"point\":\"检查归属\",\"chunkId\":11,\"quote\":\"授权检查资源归属。\"}]");
    }
    @AfterEach void logout() { UserContext.remove(); }
    @Test void hiddenCriteriaDoNotReachWireUntilExplanationIsRequested() {
        service.decorate(parent,result,List.of(source)); assertEquals("hidden",result.getCriteriaState()); assertTrue(result.getCriteria().isEmpty());
        parent.setReferenceRevealed(true); service.decorate(parent,result,List.of(source));
        assertEquals("available",result.getCriteriaState()); assertEquals("授权检查资源归属。",result.getCriteria().get(0).quote());
    }
    @Test void missingNewCriteriaAreNotPretendedToBeLegacy() {
        when(mapper.selectByRecord(42L,5L)).thenReturn(null); service.decorate(parent,result,List.of(source));
        assertEquals("unavailable",result.getCriteriaState()); assertTrue(result.getCriteria().isEmpty());
    }
    @Test void oldQuestionsDoNotQueryOrRegenerateStandards() {
        parent.setPromptVersion("chapter-self-check-v2"); service.decorate(parent,result,List.of(source));
        assertEquals("legacy",result.getCriteriaState()); verifyNoInteractions(mapper);
    }
    @Test void badQuoteSchemaOrFieldsDisableOnlyCriteria() {
        for(String raw:List.of("[]","[{\"point\":\"假的\",\"chunkId\":11,\"quote\":\"不存在\"}]","[{\"point\":\"归属\",\"chunkId\":\"11\",\"quote\":\"授权检查资源归属。\"}]")) {
            when(mapper.selectByRecord(42L,5L)).thenReturn(raw); service.decorate(parent,result,List.of(source));
            assertEquals("unavailable",result.getCriteriaState()); assertTrue(result.getCriteria().isEmpty());
        }
        when(mapper.schemaAvailable()).thenThrow(new DataAccessResourceFailureException("fixture"));
        service.decorate(parent,result,List.of(source)); assertEquals("unavailable",result.getCriteriaState());
    }
    @Test void anonymousCannotProbeNewSchema() {
        UserContext.remove(); assertThrows(BusinessException.class,service::requireAvailable); verifyNoInteractions(mapper,records);
    }
}
