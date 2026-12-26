package com.yansheng.aiknowledgebase.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Optional SM-2 spaced repetition schedule state per learning record. */
@Data
public class LearningReviewScheduleEntity {
    private Long recordId;
    private BigDecimal easeFactor;
    private Integer intervalDays;
    private Integer repetitions;
    private String lastRating;
    private LocalDateTime nextReviewAt;
    private LocalDateTime updatedAt;
}
