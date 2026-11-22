package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.*;
import org.junit.jupiter.api.*;
import java.util.List;
import java.util.function.BiConsumer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LearningFeedbackServiceTest {
    final LearningRecordService records=mock(LearningRecordService.class);
    final LearningCriteriaService criteria=mock(LearningCriteriaService.class);
    final GenerationService generation=mock(GenerationService.class);
    final TokenUsageService usage=mock(TokenUsageService.class);
    final RateLimitService rate=mock(RateLimitService.class);
    final ChatQuotaService quota=mock(ChatQuotaService.class);
    final ObjectMapper json=new ObjectMapper();
    LearningFeedbackService service;
    LearningRecordVO record;
    @BeforeEach void setup() {
        var user=new UserEntity();user.setId(5L);user.setUsername("learner");UserContext.set(user);
        record=LearningFeedbackProtocolTest.record();
        when(records.status()).thenReturn(new LearningRecordStatusVO(true,true));
        when(criteria.isEnabled()).thenReturn(true); when(records.get(9L)).thenReturn(record);
        service=new LearningFeedbackService(records,criteria,generation,usage,rate,quota,json,true,"fixture-model");
    }
    @AfterEach void logout(){UserContext.remove();}
    @Test void anonymousAndDisabledCannotReachRecordOrPaidCall() {
        UserContext.remove();assertThrows(BusinessException.class,()->service.generate(9L));
        verifyNoInteractions(records,generation,rate,quota);
        var user=new UserEntity();user.setId(5L);user.setUsername("learner");UserContext.set(user);
        var disabled=new LearningFeedbackService(records,criteria,generation,usage,rate,quota,json,false,"fixture");
        assertFalse(disabled.available());assertThrows(BusinessException.class,()->disabled.generate(9L));
        verifyNoInteractions(generation,rate,quota);
    }
    @Test void invalidRecordAndForeignOwnerCannotConsumeGeneration() {
        for(Long id:List.of(0L,-1L)) assertThrows(BusinessException.class,()->service.generate(id));
        when(records.get(9L)).thenThrow(new BusinessException("无权访问"));
        assertThrows(BusinessException.class,()->service.generate(9L));
        verifyNoInteractions(generation,rate,quota);
    }
    @Test void missingAnswerRevealOrCriteriaBlocksBeforeQuota() {
        for(int mode=0;mode<3;mode++) {
            record=LearningFeedbackProtocolTest.record();when(records.get(9L)).thenReturn(record);
            if(mode==0) record.setAnswer(null);
            if(mode==1) record.setReferenceRevealed(false);
            if(mode==2) record.setCriteriaState("legacy");
            assertThrows(BusinessException.class,()->service.generate(9L));
        }
        verifyNoInteractions(generation,rate,quota);
    }
    @Test void missingOptionalStandardOrBadQuoteBlocksBeforeGeneration() {
        record.setCriteria(List.of(new LearningCriterionVO("无依据",31L,"资料没有这句话")));
        assertThrows(BusinessException.class,()->service.generate(9L));
        verifyNoInteractions(generation,rate,quota);
    }
    @Test void quotaFailureDoesNotCallModel() {
        doThrow(new BusinessException("额度已满")).when(quota).check(5L,"learner");
        assertThrows(BusinessException.class,()->service.generate(9L));
        verify(quota).check(5L,"learner");verifyNoInteractions(generation);
    }
    @Test void returnsVersionedQuotedFeedbackAndRecordsUsageWithoutUpdatingAnswer() {
        when(generation.generate(anyString(),any())).thenAnswer(call->{
            BiConsumer<Long,Long> callback=call.getArgument(1);callback.accept(21L,15L);
            return LearningFeedbackProtocolTest.valid();
        });
        var result=service.generate(9L);
        assertEquals(9L,result.getRecordId());assertEquals(5L,result.getUserId());
        assertEquals("fixture-model",result.getModel());assertEquals("learning-feedback-v2",result.getPromptVersion());
        assertEquals("  不直接授权。\n仍要核对归属。  ",record.getAnswer());
        verify(rate).check(5L,"chat",10);verify(quota).check(5L,"learner");verify(usage).recordChat(5L,21L,15L);
        verify(records,times(2)).get(9L);verify(records,never()).saveAnswer(any(),any());
    }
    @Test void changedSourceUsesFrozenTextButPostGenerationDeletionRejectsResponse() {
        record.setSourceState("changed");
        when(generation.generate(anyString(),any())).thenReturn(LearningFeedbackProtocolTest.valid());
        assertEquals("changed",service.generate(9L).getSourceState());
        when(records.get(9L)).thenReturn(record).thenThrow(new BusinessException("已删除"));
        assertThrows(BusinessException.class,()->service.generate(9L));
    }
    @Test void failedModelDoesNotReplaceOriginalAnswerOrLeakProviderMessage() {
        when(generation.generate(anyString(),any())).thenThrow(new RuntimeException("provider secret"));
        var failure=assertThrows(BusinessException.class,()->service.generate(9L));
        assertFalse(failure.getMessage().contains("provider secret"));
        assertEquals("  不直接授权。\n仍要核对归属。  ",record.getAnswer());
        verify(records,never()).saveAnswer(any(),any());
    }
    @Test void durableModeBlocksLegacyPreviewBypass() {
        org.springframework.test.util.ReflectionTestUtils.setField(service,"historyEnabled",true);
        assertThrows(BusinessException.class,()->service.generate(9L));verifyNoInteractions(generation,rate,quota);
    }
}
