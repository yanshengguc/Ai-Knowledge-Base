package com.yansheng.aiknowledgebase.vo;

import lombok.Data;
import java.time.LocalDateTime;

/** Queue metadata deliberately excludes answers, explanations and source text. */
@Data
public class LearningReviewItemVO {
    private Long recordId;
    private Long knowledgeId;
    private Long fileId;
    private String fileName;
    private String title;
    private String question;
    private LocalDateTime lastAnsweredAt;
    private LocalDateTime dueAt;
    private Integer intervalDays;
    private Integer repetitions;
    private String lastRating;
    private Boolean scheduleAvailable;
}
