package com.yansheng.aiknowledgebase.vo;

import java.time.LocalDateTime;

public record MemoryRecordVO(String id, String content, String state, String deletedReason,
                             LocalDateTime createdAt, LocalDateTime expiresAt,
                             LocalDateTime deletedAt, String error) {
}
