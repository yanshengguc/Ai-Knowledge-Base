package com.yansheng.aiknowledgebase.entity;
import lombok.Data;
import java.time.LocalDateTime;
@Data
public class LearningFeedbackHistoryEntity {
    private Long recordId;
    private String requestId;
    private String inputHash;
    private String state;
    private String resultJson;
    private Boolean questioned;
    private LocalDateTime createdAt;
    private LocalDateTime completedAt;
}
