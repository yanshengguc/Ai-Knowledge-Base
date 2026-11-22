package com.yansheng.aiknowledgebase.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** An immutable reanswer to a server-owned question and its original source snapshot. */
@Data
public class LearningAnswerAttempt {
    private Long id;
    private Long recordId;
    private String requestId;
    private String answer;
    private Boolean answeredAfterReveal;
    private LocalDateTime answeredAt;
}
