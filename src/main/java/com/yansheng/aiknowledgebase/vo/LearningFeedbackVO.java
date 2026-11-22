package com.yansheng.aiknowledgebase.vo;

import lombok.Data;
import java.util.List;

/** Ephemeral feedback for the immutable first answer, never a score or mastery claim. */
@Data
public class LearningFeedbackVO {
    private Long recordId;
    private Long userId;
    private String promptVersion;
    private String model;
    private String sourceState;
    private String overall;
    private String summary;
    private String followUp;
    private List<Item> items;
    public record Item(int criterionIndex, String point, Long chunkId, String status,
                       String answerQuote, String sourceQuote, String reason) {}
}
