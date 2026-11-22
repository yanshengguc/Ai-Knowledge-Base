package com.yansheng.aiknowledgebase.vo;
import java.time.LocalDateTime;
public record SavedLearningFeedbackVO(Long recordId,Long userId,String requestId,String state,boolean questioned,
    LocalDateTime createdAt,LocalDateTime completedAt,LearningFeedbackVO feedback) {}
