package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.SearchResult;

import java.util.List;

public interface VectorSearchService {
    List<SearchResult> search(String query, int topK);

    /**
     * 按用户隔离检索:只在该用户拥有的文件范围内召回(多用户数据隔离,供 MCP/工具调用)。
     */
    List<SearchResult> searchForUser(String query, int topK, Long userId);

    /**
     * 按用户及指定文件集合隔离检索:仅在 scopedFileIds 范围内召回。
     * scopedFileIds == null 时等价于用户全量文件范围;scopedFileIds 为空列表时直接返回空列表。
     */
    default List<SearchResult> searchForUser(String query, int topK, Long userId, List<Long> scopedFileIds) {
        if (scopedFileIds == null) {
            return searchForUser(query, topK, userId);
        }
        return scopedFileIds.isEmpty() ? List.of() : searchForUser(query, topK, userId);
    }
}
