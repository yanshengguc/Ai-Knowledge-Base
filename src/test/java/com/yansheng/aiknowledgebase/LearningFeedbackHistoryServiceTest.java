package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningFeedbackHistoryMapper;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.*;
import java.time.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LearningFeedbackHistoryServiceTest {
    final LearningRecordService records=mock(LearningRecordService.class);
    final LearningFeedbackService generation=mock(LearningFeedbackService.class);
    final LearningFeedbackHistoryMapper mapper=mock(LearningFeedbackHistoryMapper.class);
    final ObjectMapper json=new ObjectMapper();
    final AtomicReference<LearningFeedbackHistoryEntity> row=new AtomicReference<>();
    final Clock clock=Clock.fixed(Instant.parse("2026-10-09T00:00:00Z"),ZoneOffset.UTC);
    final String key=UUID.randomUUID().toString();
    LearningRecordVO record; LearningFeedbackHistoryService service;
    @BeforeEach void setup() throws Exception {
        var user=new UserEntity();user.setId(5L);user.setUsername("learner");UserContext.set(user);
        record=LearningFeedbackProtocolTest.record();when(records.get(9L)).thenReturn(record);
        when(generation.available()).thenReturn(true);when(generation.validateForGeneration(9L)).thenReturn(record);
        when(mapper.schemaAvailable()).thenReturn(true);
        var result=LearningFeedbackProtocol.parse(json,LearningFeedbackProtocolTest.valid(),record);
        result.setRecordId(9L);result.setUserId(5L);result.setModel("fixture-model");result.setPromptVersion("learning-feedback-v2");result.setSourceState("current");
        when(generation.generatePrepared(record)).thenReturn(result);
        when(mapper.selectOwned(9L,5L)).thenAnswer(call->row.get());
        when(mapper.claim(eq(9L),eq(5L),anyString(),anyString())).thenAnswer(call->{
            if(row.get()!=null)throw new DuplicateKeyException("race");
            var value=new LearningFeedbackHistoryEntity();value.setRecordId(9L);value.setRequestId(call.getArgument(2));value.setInputHash(call.getArgument(3));value.setState("PENDING");value.setQuestioned(false);value.setCreatedAt(LocalDateTime.now(clock));row.set(value);return 1;
        });
        when(mapper.complete(eq(9L),eq(5L),anyString(),anyString(),anyString())).thenAnswer(call->{row.get().setState("SUCCEEDED");row.get().setResultJson(call.getArgument(4));row.get().setCompletedAt(LocalDateTime.now(clock));return 1;});
        when(mapper.markUnknown(eq(9L),eq(5L),anyString())).thenAnswer(call->{if(!"PENDING".equals(row.get().getState()))return 0;row.get().setState("UNKNOWN");row.get().setCompletedAt(LocalDateTime.now(clock));return 1;});
        when(mapper.setQuestioned(eq(9L),eq(5L),anyBoolean())).thenAnswer(call->{row.get().setQuestioned(call.getArgument(2));return 1;});
        service=new LearningFeedbackHistoryService(records,generation,mapper,json,true,clock);
    }
    @AfterEach void logout(){UserContext.remove();}
    @Test void savedResultSurvivesNewServiceAndAnyDuplicateRequestWithoutModelCall() {
        var first=service.start(9L,key);assertEquals("SUCCEEDED",first.state());assertNotNull(first.feedback());
        assertEquals(key,service.start(9L,UUID.randomUUID().toString()).requestId());
        var restarted=new LearningFeedbackHistoryService(records,generation,mapper,json,true,clock);
        assertEquals(first.feedback().getItems(),restarted.get(9L).feedback().getItems());
        verify(generation,times(1)).generatePrepared(record);verify(records,never()).saveAnswer(any(),any());
    }
    @Test void pendingAfterCrashBecomesReadOnlyUnknownAndCannotRegenerate() {
        service.start(9L,key);row.get().setState("PENDING");row.get().setResultJson(null);row.get().setCompletedAt(null);row.get().setCreatedAt(LocalDateTime.now(clock).minusMinutes(16));clearInvocations(generation);
        assertEquals("UNKNOWN",service.get(9L).state());assertNull(service.start(9L,key).feedback());
        assertEquals("PENDING",row.get().getState());verify(generation,never()).generatePrepared(any());
    }
    @Test void uniqueClaimLoserOnlyReadsExistingPendingAndNeverCallsModel() {
        when(mapper.claim(eq(9L),eq(5L),anyString(),anyString())).thenAnswer(call->{var r=new LearningFeedbackHistoryEntity();r.setRecordId(9L);r.setRequestId(key);r.setInputHash(call.getArgument(3));r.setState("PENDING");r.setQuestioned(false);r.setCreatedAt(LocalDateTime.now(clock));row.set(r);throw new DuplicateKeyException("race");});
        assertEquals("PENDING",service.start(9L,key).state());verify(generation,never()).generatePrepared(any());
    }
    @Test void claimFailureNeverCallsProvider() {
        when(mapper.claim(anyLong(),anyLong(),anyString(),anyString())).thenThrow(new DataAccessResourceFailureException("private"));
        assertThrows(BusinessException.class,()->service.start(9L,key));verify(generation,never()).generatePrepared(any());
    }
    @Test void modelFailureIsUnknownAndRepeatNeverRestartsIt() {
        when(generation.generatePrepared(record)).thenThrow(new RuntimeException("provider-secret"));
        var value=service.start(9L,key);assertEquals("UNKNOWN",value.state());assertNull(value.feedback());
        assertEquals("UNKNOWN",service.start(9L,key).state());verify(generation,times(1)).generatePrepared(record);
    }
    @Test void unconfirmedPersistenceCannotReturnTransientResultAsSaved() {
        when(mapper.complete(anyLong(),anyLong(),anyString(),anyString(),anyString())).thenThrow(new DataAccessResourceFailureException("uncertain"));
        var value=service.start(9L,key);assertEquals("UNKNOWN",value.state());assertNull(value.feedback());
        assertEquals("UNKNOWN",service.start(9L,key).state());verify(generation,times(1)).generatePrepared(record);
    }
    @Test void acknowledgedDatabaseResultIsReadBackEvenIfCompletionResponseWasLost() {
        when(mapper.complete(anyLong(),anyLong(),anyString(),anyString(),anyString())).thenAnswer(call->{row.get().setState("SUCCEEDED");row.get().setResultJson(call.getArgument(4));row.get().setCompletedAt(LocalDateTime.now(clock));throw new DataAccessResourceFailureException("response lost after commit");});
        assertEquals("SUCCEEDED",service.start(9L,key).state());verify(generation,times(1)).generatePrepared(record);
    }
    @Test void ownershipAndInvalidKeysBlockBeforeClaimOrModel() {
        assertThrows(BusinessException.class,()->service.start(9L,"not-uuid"));
        record.setUserId(7L);assertThrows(BusinessException.class,()->service.start(9L,key));
        verify(mapper,never()).claim(anyLong(),anyLong(),anyString(),anyString());verify(generation,never()).generatePrepared(any());
    }
    @Test void disabledMissingTableAndAnonymousDoNotReachProvider() {
        var disabled=new LearningFeedbackHistoryService(records,generation,mapper,json,false,clock);assertFalse(disabled.status().isAvailable());
        assertThrows(BusinessException.class,()->disabled.start(9L,key));when(mapper.schemaAvailable()).thenReturn(false);
        assertFalse(service.status().isAvailable());assertThrows(BusinessException.class,()->service.start(9L,key));
        UserContext.remove();assertThrows(BusinessException.class,()->service.get(9L));verify(generation,never()).generatePrepared(any());
    }
    @Test void changedSnapshotCannotServeOldFeedbackOrStartNewGeneration() {
        service.start(9L,key);record.setAnswer("another answer");assertThrows(BusinessException.class,()->service.get(9L));
        assertThrows(BusinessException.class,()->service.start(9L,key));verify(generation,times(1)).generatePrepared(any());
    }
    @Test void questionedIsServerConfirmedAndRequiresSuccessfulFeedback() {
        service.start(9L,key);assertTrue(service.questioned(9L,true).questioned());assertFalse(service.questioned(9L,false).questioned());
        doReturn(0).when(mapper).setQuestioned(9L,5L,true);assertThrows(BusinessException.class,()->service.questioned(9L,true));assertFalse(service.get(9L).questioned());
        row.get().setState("UNKNOWN");row.get().setResultJson(null);assertThrows(BusinessException.class,()->service.questioned(9L,true));
    }
    @Test void corruptStoredFeedbackIsRejectedWithoutRegenerating() {
        service.start(9L,key);row.get().setResultJson("{\"overall\":\"acceptable\"}");assertThrows(BusinessException.class,()->service.get(9L));verify(generation,times(1)).generatePrepared(any());
    }
    @Test void deletionDuringGenerationDoesNotSaveOrReturnFeedback() {
        when(generation.generatePrepared(record)).thenAnswer(call->{when(records.get(9L)).thenThrow(new BusinessException("deleted"));return new LearningFeedbackVO();});
        assertThrows(BusinessException.class,()->service.start(9L,key));verify(mapper,never()).complete(anyLong(),anyLong(),anyString(),anyString(),anyString());
    }
}
