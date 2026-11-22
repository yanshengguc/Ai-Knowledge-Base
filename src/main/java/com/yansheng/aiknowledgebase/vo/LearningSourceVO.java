package com.yansheng.aiknowledgebase.vo;

import lombok.Data;

/** Original validated text; the hash always covers exact UTF-8 content. */
@Data
public class LearningSourceVO {
    private Long fileId;
    private Long chunkId;
    private Integer chunkIndex;
    private String content;
    private String hash;
    private String fileName;
}
