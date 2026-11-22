package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.controller.LearningFeedbackController;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordStatusVO;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LearningFeedbackControllerTest {
    final LearningRecordService records=mock(LearningRecordService.class);
    final LearningCriteriaService criteria=mock(LearningCriteriaService.class);
    final GenerationService generation=mock(GenerationService.class);
    final TokenUsageService usage=mock(TokenUsageService.class);
    final RateLimitService rate=mock(RateLimitService.class);
    final ChatQuotaService quota=mock(ChatQuotaService.class);
    MockMvc http;
    @BeforeEach void setup() {
        var user=new UserEntity();user.setId(5L);user.setUsername("learner");UserContext.set(user);
        when(records.status()).thenReturn(new LearningRecordStatusVO(true,true));when(criteria.isEnabled()).thenReturn(true);
        when(records.get(9L)).thenReturn(LearningFeedbackProtocolTest.record());
        when(generation.generate(anyString(),any())).thenReturn(LearningFeedbackProtocolTest.valid());
        var service=new LearningFeedbackService(records,criteria,generation,usage,rate,quota,new ObjectMapper(),true,"fixture-model");
        http=MockMvcBuilders.standaloneSetup(new LearningFeedbackController(service))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    @AfterEach void logout(){UserContext.remove();}
    @Test void statusIsReadOnlyAndExplicitPostReturnsQuotedFirstAnswerFeedback() throws Exception {
        http.perform(get("/api/learning/feedback/status")).andExpect(jsonPath("$.data").value(true));
        verifyNoInteractions(generation,rate,quota);
        http.perform(post("/api/learning/records/9/feedback")).andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.recordId").value(9))
            .andExpect(jsonPath("$.data.items[0].chunkId").value(31)).andExpect(jsonPath("$.data.promptVersion").value("learning-feedback-v2"));
    }
    @Test void anonymousCannotProbeAvailabilityOrGenerate() throws Exception {
        UserContext.remove();
        http.perform(get("/api/learning/feedback/status")).andExpect(jsonPath("$.code").value(500));
        http.perform(post("/api/learning/records/9/feedback")).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(generation,records,rate,quota);
    }
    @Test void malformedAndInvalidIdsNeverReachProvider() throws Exception {
        http.perform(post("/api/learning/records/no/feedback")).andExpect(jsonPath("$.code").value(500));
        http.perform(post("/api/learning/records/0/feedback")).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(generation,rate,quota);
    }
}
