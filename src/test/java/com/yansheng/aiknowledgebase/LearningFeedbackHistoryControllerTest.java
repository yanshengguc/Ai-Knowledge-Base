package com.yansheng.aiknowledgebase;
import com.yansheng.aiknowledgebase.controller.LearningFeedbackHistoryController;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.LearningFeedbackHistoryService;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class LearningFeedbackHistoryControllerTest {
    final LearningFeedbackHistoryService service=mock(LearningFeedbackHistoryService.class);MockMvc http;
    @BeforeEach void setup(){http=MockMvcBuilders.standaloneSetup(new LearningFeedbackHistoryController(service)).setControllerAdvice(new GlobalExceptionHandler()).build();}
    @Test void readingNeverGenerates() throws Exception {
        http.perform(get("/api/learning/records/9/feedback/saved")).andExpect(jsonPath("$.code").value(200));
        verify(service).get(9L);verify(service,never()).start(any(),any());
    }
    @Test void explicitPostMapsOnlyRequestKeyAndPutMapsConfirmedBoolean() throws Exception {
        http.perform(post("/api/learning/records/9/feedback/saved").contentType("application/json").content("{\"requestId\":\"11111111-1111-4111-8111-111111111111\"}")).andExpect(jsonPath("$.code").value(200));
        verify(service).start(9L,"11111111-1111-4111-8111-111111111111");
        http.perform(put("/api/learning/records/9/feedback/saved/questioned").contentType("application/json").content("{\"questioned\":false}")).andExpect(jsonPath("$.code").value(200));verify(service).questioned(9L,false);
    }
    @Test void absentBodyAndNullQuestionFlagAreRejectedBeforeService() throws Exception {
        http.perform(post("/api/learning/records/9/feedback/saved")).andExpect(jsonPath("$.code").value(500));
        http.perform(put("/api/learning/records/9/feedback/saved/questioned").contentType("application/json").content("{}")).andExpect(jsonPath("$.code").value(500));verifyNoInteractions(service);
    }
}
