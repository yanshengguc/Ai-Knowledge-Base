package com.yansheng.aiknowledgebase.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** Immutable question/source snapshot plus one exact learner answer. */
@Data
public class LearningRecordEntity {
    private Long id;
    private Long userId;
    private Long fileId;
    private Long originalNodeId;
    private String chapterTitle;
    private String question;
    private String referenceAnswer;
    private String sourcesSnapshot;
    private String sourceHash;
    private String answer;
    private Boolean referenceRevealed;
    private Boolean answeredAfterReveal;
    private String promptVersion;
    private String generationModel;
    private LocalDateTime generatedAt;
    private LocalDateTime answeredAt;
}
