package com.yansheng.aiknowledgebase.vo;

/** Server-mapped source identity and exact frozen source quotation. */
public record LearningCriterionVO(String point, Long chunkId, String quote) {
    public String getPoint() { return point; }
    public Long getChunkId() { return chunkId; }
    public String getQuote() { return quote; }
}
