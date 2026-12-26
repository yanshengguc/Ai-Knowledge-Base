package com.yansheng.aiknowledgebase.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Setter
@Getter
public class KnowledgeVO {
    private Long id;
    private String title;
    private String category;
    private String author;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    /** 书目卡片聚合元信息(可选扩展字段,兼容既有列表调用方) */
    private Integer fileCount;
    private Integer waypointCount;
    private Integer questTotal;
    private Integer questMastered;
}
