package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.controller.LearningAttemptController;
import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.LearningAttemptService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LearningAttemptControllerTest {
    private LearningAttemptService service; private RateLimitService rate; private MockMvc http;
    @BeforeEach void setup() {
        service=mock(LearningAttemptService.class); rate=mock(RateLimitService.class);
        http=MockMvcBuilders.standaloneSetup(new LearningAttemptController(service,rate)).setControllerAdvice(new GlobalExceptionHandler()).build();
        UserEntity user=new UserEntity(); user.setId(5L); user.setUsername("test"); UserContext.set(user);
    }
    @AfterEach void cleanup() { UserContext.remove(); }
    @Test void exactPayloadIsPassedWithSeparateWriteRate() throws Exception {
        var saved=new LearningAnswerAttempt(); saved.setAnswer("  again\nexact  ");
        when(service.save(42L,"bddc2c29-1932-42f7-a9d7-6ed1fd7edc23",saved.getAnswer())).thenReturn(saved);
        http.perform(post("/api/learning/records/42/attempts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"bddc2c29-1932-42f7-a9d7-6ed1fd7edc23\",\"answer\":\"  again\\nexact  \"}"))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.answer").value(saved.getAnswer()));
        verify(rate).check(5L,"learning-attempt",10);
    }
    @Test void anonymousRoutesNeverReachStorage() throws Exception {
        UserContext.remove();
        http.perform(get("/api/learning/records/attempts/status")).andExpect(jsonPath("$.code").value(500));
        http.perform(get("/api/learning/records/42/attempts")).andExpect(jsonPath("$.code").value(500));
        http.perform(post("/api/learning/records/42/attempts").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(service,rate);
    }
    @Test void missingPayloadCannotWrite() throws Exception {
        http.perform(post("/api/learning/records/42/attempts")).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(service,rate);
    }
    @Test void unavailableStatusIsAnExplicitFalse() throws Exception {
        http.perform(get("/api/learning/records/attempts/status"))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data").value(false));
        verifyNoInteractions(rate);
    }
}
