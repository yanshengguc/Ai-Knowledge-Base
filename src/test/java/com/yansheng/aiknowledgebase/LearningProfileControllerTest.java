package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.config.JwtAuthenticationFilter;
import com.yansheng.aiknowledgebase.controller.LearningProfileController;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.handler.GlobalExceptionHandler;
import com.yansheng.aiknowledgebase.service.LearningProfileService;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningProfileVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LearningProfileControllerTest {
    private final JwtUtil jwt = new JwtUtil("offline-learning-profile-secret-at-least-32-bytes");

    @AfterEach
    void cleanup() {
        UserContext.remove();
    }

    @Test
    void anonymousCannotReadProfile() throws Exception {
        LearningProfileService service = mock(LearningProfileService.class);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(new LearningProfileController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        standalone.perform(get("/api/learning/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("请先登录"));

        MockMvc filtered = MockMvcBuilders.standaloneSetup(new LearningProfileController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilter(new JwtAuthenticationFilter(jwt))
                .build();
        filtered.perform(get("/api/learning/profile")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void authenticatedUserReceivesFullProfileContract() throws Exception {
        LearningProfileService service = mock(LearningProfileService.class);
        LearningProfileVO vo = new LearningProfileVO();
        vo.setRecordsAvailable(true);
        vo.setScheduleEnabled(true);
        vo.setTotalBooks(1);
        vo.setTotalRecords(4);
        vo.setAnsweredCount(3);
        vo.setMasteredCount(2);
        vo.setDueCount(1);
        vo.setWeakCount(2);
        vo.setOverallMasteryRate(50.0);

        LearningProfileVO.BookStatVO book = new LearningProfileVO.BookStatVO();
        book.setKnowledgeId(10L);
        book.setTitle("Redis 设计与实现");
        book.setCategory("存储");
        book.setRecordCount(4);
        book.setAnsweredCount(3);
        book.setMasteredCount(2);
        book.setDueCount(1);
        book.setWeakCount(2);
        book.setMasteryRate(50.0);
        vo.setBooks(List.of(book));

        LearningProfileVO.CategoryStatVO cat = new LearningProfileVO.CategoryStatVO();
        cat.setCategory("存储");
        cat.setBookCount(1);
        cat.setRecordCount(4);
        cat.setMasteredCount(2);
        cat.setDueCount(1);
        cat.setWeakCount(2);
        cat.setMasteryRate(50.0);
        vo.setCategories(List.of(cat));

        LearningProfileVO.WeakChapterVO weak = new LearningProfileVO.WeakChapterVO();
        weak.setRecordId(99L);
        weak.setKnowledgeId(10L);
        weak.setKnowledgeTitle("Redis 设计与实现");
        weak.setFileId(20L);
        weak.setFileName("rdb.md");
        weak.setNodeId(30L);
        weak.setChapterTitle("RDB 持久化");
        weak.setQuestion("bgsave 如何不阻塞主线程？");
        weak.setReason("rating_again");
        weak.setEaseFactor(new BigDecimal("2.30"));
        weak.setIntervalDays(1);
        weak.setLastRating("again");
        vo.setWeakChapters(List.of(weak));

        when(service.profile()).thenReturn(vo);

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LearningProfileController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilter(new JwtAuthenticationFilter(jwt))
                .build();

        mvc.perform(get("/api/learning/profile")
                        .header("Authorization", "Bearer " + jwt.generateToken(5L, "learner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.recordsAvailable").value(true))
                .andExpect(jsonPath("$.data.scheduleEnabled").value(true))
                .andExpect(jsonPath("$.data.totalBooks").value(1))
                .andExpect(jsonPath("$.data.overallMasteryRate").value(50.0))
                .andExpect(jsonPath("$.data.books[0].title").value("Redis 设计与实现"))
                .andExpect(jsonPath("$.data.categories[0].category").value("存储"))
                .andExpect(jsonPath("$.data.weakChapters[0].nodeId").value(30))
                .andExpect(jsonPath("$.data.weakChapters[0].reason").value("rating_again"));

        UserEntity user = new UserEntity();
        user.setId(5L);
        user.setUsername("learner");
        UserContext.set(user);
        verify(service).profile();
    }
}
