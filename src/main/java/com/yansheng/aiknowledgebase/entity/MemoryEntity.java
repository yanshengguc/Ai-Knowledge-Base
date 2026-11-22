package com.yansheng.aiknowledgebase.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class MemoryEntity {
    private String id;
    private Long userId;
    private String content;
    private String contentHash;
    private Integer liveMarker;
    private String syncState;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime deletedAt;
    private String deletedReason;
    private String claimToken;
    private LocalDateTime claimUntil;
    private Integer attemptCount;
    private String lastError;
    private LocalDateTime updatedAt;
}
