package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.LearningController;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.LearningSelfCheckService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningSelfCheckVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LearningSelfCheckControllerTest {
    private LearningSelfCheckService learning;
    private RateLimitService rate;
    private ChatQuotaService quota;
    private MockMvc http;

    @BeforeEach
    void setUp() throws Exception {
        learning = mock(LearningSelfCheckService.class);
        rate = mock(RateLimitService.class);
        quota = mock(ChatQuotaService.class);
        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("learner");
        UserContext.set(user);
        LearningController controller = new LearningController(learning, rate, quota);
        http = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void cleanup() {
        UserContext.remove();
    }

    @Test
    void exposesGeneratedQuestionWithNormalResultEnvelopeAndSharedChatCostLimits() throws Exception {
        LearningSelfCheckVO result = new LearningSelfCheckVO();
        result.setNodeId(7L);
        result.setFileId(9L);
        result.setTitle("章节");
        result.setQuestion("解释关键概念？");
        result.setReferenceAnswer("参考解释");
        result.setSources(List.of());
        when(learning.generate(7L)).thenReturn(result);
        http.perform(post("/api/learning/self-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.nodeId").value(7))
                .andExpect(jsonPath("$.data.question").value("解释关键概念？"))
                .andExpect(jsonPath("$.data.referenceAnswer").value("参考解释"));
        verify(rate).check(5L, "chat", 10);
        verify(quota).check(5L, "learner");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"nodeId\":null}", "{\"nodeId\":0}", "{\"nodeId\":-7}", "null"})
    void invalidScopeIsRejectedBeforeAnyExpensiveCall(String payload) throws Exception {
        http.perform(post("/api/learning/self-check").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, quota, rate);
    }

    @Test
    void missingIdentityIsRejectedBeforeCostLimitsAndGeneration() throws Exception {
        UserContext.remove();
        http.perform(post("/api/learning/self-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":7}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, quota, rate);
    }

    @Test
    void exhaustedDailyQuotaDoesNotReachGeneration() throws Exception {
        doThrow(new BusinessException("今日额度已用完")).when(quota).check(5L, "learner");
        http.perform(post("/api/learning/self-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":7}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning);
    }

    @Test
    void sharedRateLimitRejectsBeforeDailyQuotaAndGeneration() throws Exception {
        doThrow(new BusinessException("请求太频繁")).when(rate).check(5L, "chat", 10);
        http.perform(post("/api/learning/self-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":7}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, quota);
    }
}
