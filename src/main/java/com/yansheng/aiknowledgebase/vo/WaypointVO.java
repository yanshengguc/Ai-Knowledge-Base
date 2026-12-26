package com.yansheng.aiknowledgebase.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class WaypointVO {
    private Long id;
    private Long knowledgeId;
    private String knowledgeTitle;
    private Long fileId;
    private String fileName;
    private String title;
    private String excerpt;
    private String note;
    private String tag;
    private Long targetWaypointId;
    private String targetTitle;
    private Long targetFileId;
    private String targetFileName;
    private String targetExcerpt;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
