package com.yansheng.aiknowledgebase.vo;

import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class LearningRecordVO {
    private Long id;
    private Long userId;
    private Long nodeId;
    private Long fileId;
    private String title;
    private String question;
    private String answer;
    private boolean referenceRevealed;
    private Boolean answeredAfterReveal;
    private String referenceAnswer;
    private List<LearningSourceVO> sources;
    private String sourceState;
    private LocalDateTime createdAt;
    private LocalDateTime answeredAt;
    private String criteriaState = "legacy";
    private List<LearningCriterionVO> criteria = List.of();
}
