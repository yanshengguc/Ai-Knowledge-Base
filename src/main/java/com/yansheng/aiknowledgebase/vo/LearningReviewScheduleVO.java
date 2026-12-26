package com.yansheng.aiknowledgebase.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class LearningReviewScheduleVO {
    private Long recordId;
    private BigDecimal easeFactor;
    private Integer intervalDays;
    private Integer repetitions;
    private String lastRating;
    private LocalDateTime nextReviewAt;
    private LocalDateTime updatedAt;
}
