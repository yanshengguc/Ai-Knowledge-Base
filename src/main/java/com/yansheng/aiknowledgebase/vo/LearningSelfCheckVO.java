package com.yansheng.aiknowledgebase.vo;

import com.yansheng.aiknowledgebase.entity.SearchResult;
import lombok.Data;

import java.util.List;

/** One generated chapter self-check; no learner answer, score, or persistent session. */
@Data
public class LearningSelfCheckVO {
    private Long nodeId;
    private Long fileId;
    private String title;
    private String question;
    private String referenceAnswer;
    private List<SearchResult> sources;
}
