package com.yansheng.aiknowledgebase.vo;

public record MemoryRetryVO(int processed, int ready, int deleted, int pending, int busy) {
}
