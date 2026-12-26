package com.yansheng.aiknowledgebase.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 用户自定义跳转点(Waypoint)实体。
 * 支持在文档原文的任意段落钉下具名锚点，并可选串联到另一个跳转点形成跨书任务传送链。
 */
@Getter
@Setter
public class WaypointEntity {
    private Long id;
    private Long userId;
    private Long knowledgeId;
    private Long fileId;
    private String title;
    private String excerpt;
    private String note;
    private String tag;
    private Long targetWaypointId;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
