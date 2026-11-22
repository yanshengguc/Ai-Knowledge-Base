package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.LearningRecordController;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.LearningRecordService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordStatusVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LearningRecordControllerTest {
    private LearningRecordService learning;
    private RateLimitService rate;
    private ChatQuotaService quota;
    private MockMvc http;

    @BeforeEach
    void setUp() throws Exception {
        learning = mock(LearningRecordService.class);
        rate = mock(RateLimitService.class); quota = mock(ChatQuotaService.class);
        UserEntity user = new UserEntity(); user.setId(5L); user.setUsername("learner"); UserContext.set(user);
        LearningRecordController controller = new LearningRecordController(learning, rate, quota);
        http = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach void cleanup() { UserContext.remove(); }

    @Test void statusReturnsOptionalAvailabilityWithoutModelCostChecks() throws Exception {
        when(learning.status()).thenReturn(new LearningRecordStatusVO(false, false));
        http.perform(get("/api/learning/records/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false)).andExpect(jsonPath("$.data.available").value(false));
        verifyNoInteractions(rate, quota);
    }

    @Test void createUsesSharedCostControlsAndHidesExplanation() throws Exception {
        LearningRecordVO record = new LearningRecordVO(); record.setId(42L); record.setQuestion("Question?");
        record.setSources(List.of());
        when(learning.create(7L)).thenReturn(record);
        http.perform(post("/api/learning/records").contentType(MediaType.APPLICATION_JSON).content("{\"nodeId\":7}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(42)).andExpect(jsonPath("$.data.referenceRevealed").value(false))
                .andExpect(jsonPath("$.data.referenceAnswer").isEmpty());
        verify(rate).check(5L, "chat", 10); verify(quota).check(5L, "learner");
    }

    @Test void unavailableStorageRejectsBeforeCostChecksOrGeneration() throws Exception {
        doThrow(new BusinessException("unavailable")).when(learning).requireAvailable();
        http.perform(post("/api/learning/records").contentType(MediaType.APPLICATION_JSON).content("{\"nodeId\":7}"))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(rate, quota); verify(learning, never()).create(anyLong());
    }

    @ParameterizedTest @ValueSource(strings={"{}", "null", "{\"nodeId\":0}", "{\"nodeId\":-1}"})
    void badScopeRejectsBeforeAvailabilityCostChecksOrGeneration(String payload) throws Exception {
        http.perform(post("/api/learning/records").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, rate, quota);
    }

    @Test void quotaExhaustionDoesNotGenerate() throws Exception {
        doThrow(new BusinessException("exhausted")).when(quota).check(5L, "learner");
        http.perform(post("/api/learning/records").contentType(MediaType.APPLICATION_JSON).content("{\"nodeId\":7}"))
                .andExpect(jsonPath("$.code").value(500));
        verify(learning, never()).create(anyLong());
    }

    @Test void savePassesExactAnswerAndNeverChargesForGeneration() throws Exception {
        LearningRecordVO record = new LearningRecordVO(); record.setAnswer("  original\nanswer  ");
        when(learning.saveAnswer(42L, "  original\nanswer  ")).thenReturn(record);
        http.perform(put("/api/learning/records/42/answer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":\"  original\\nanswer  \"}"))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.answer").value("  original\nanswer  "));
        verify(learning).saveAnswer(42L, "  original\nanswer  "); verifyNoInteractions(rate, quota);
    }

    @ParameterizedTest @ValueSource(strings={"{}", "null", "{\"answer\":\"  \"}"})
    void badAnswerRejectsBeforeMutation(String payload) throws Exception {
        http.perform(put("/api/learning/records/42/answer").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, rate, quota);
    }

    @Test void recoveryListRevealAndDeleteDoNotUsePaidModelLimits() throws Exception {
        LearningRecordVO record = new LearningRecordVO(); record.setId(42L);
        when(learning.get(42L)).thenReturn(record); when(learning.list(9L)).thenReturn(List.of(record));
        when(learning.reveal(42L)).thenReturn(record);
        http.perform(get("/api/learning/records/42")).andExpect(jsonPath("$.data.id").value(42));
        http.perform(get("/api/learning/records").param("fileId", "9")).andExpect(jsonPath("$.data[0].id").value(42));
        http.perform(post("/api/learning/records/42/reveal")).andExpect(jsonPath("$.code").value(200));
        http.perform(delete("/api/learning/records/42")).andExpect(jsonPath("$.code").value(200));
        verify(learning).delete(42L); verifyNoInteractions(rate, quota);
    }

    @Test void missingIdentityRejectsWithoutCallingAnyService() throws Exception {
        UserContext.remove();
        http.perform(post("/api/learning/records").contentType(MediaType.APPLICATION_JSON).content("{\"nodeId\":7}"))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(learning, rate, quota);
    }
}
