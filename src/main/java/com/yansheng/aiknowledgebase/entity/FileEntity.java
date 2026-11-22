package com.yansheng.aiknowledgebase.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Setter
@Getter
public class FileEntity {
    private Long id;
    private Long userId;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String fileUrl;
    private Long knowledgeId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String status;
    /** 处理失败原因(FAILED 时;SUCCESS 为 null) */
    private String errorMsg;
    private String failureStage;
    /** Optional saved-chunk retry identity; never exposed as client credentials. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String operationKind;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String claimToken;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private LocalDateTime claimUntil;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Boolean retryRecoveryExpired;
}
