package com.yansheng.aiknowledgebase.vo;

import com.yansheng.aiknowledgebase.entity.SearchResult;

import java.util.List;

/**
 * 检索结果与透明元数据的聚合载体。
 */
public record RetrievalOutcome(List<SearchResult> results, RetrievalMeta meta) {
}
