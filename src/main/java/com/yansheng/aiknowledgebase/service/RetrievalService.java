package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.vo.RetrievalMeta;
import com.yansheng.aiknowledgebase.vo.RetrievalOutcome;

import java.util.List;
import java.util.Objects;

public interface RetrievalService {
    List<SearchResult> retrieveTopK(String queryText);

    /**
     * 按指定知识条目(书目)范围检索。knowledgeIds 为 null 或空列表时等价于全库检索。
     */
    default List<SearchResult> retrieveTopK(String queryText, List<Long> knowledgeIds) {
        return retrieveTopK(queryText);
    }

    /**
     * 检索并返回透明元数据。默认实现兼容仅覆写 retrieveTopK 的测试桩或旧实现。
     */
    default RetrievalOutcome retrieveWithMeta(String queryText, List<Long> knowledgeIds) {
        long startNanos = System.nanoTime();
        List<SearchResult> results = (knowledgeIds != null && !knowledgeIds.isEmpty())
                ? retrieveTopK(queryText, knowledgeIds)
                : retrieveTopK(queryText);
        List<SearchResult> safeResults = results == null ? List.of() : results;
        RetrievalMeta meta = new RetrievalMeta();
        meta.setFinalCount(safeResults.size());
        meta.setScopedCount(knowledgeIds == null ? 0
                : (int) knowledgeIds.stream().filter(Objects::nonNull).distinct().count());
        meta.setElapsedMs(Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L));
        return new RetrievalOutcome(safeResults, meta);
    }

    /**
     * 失效某个用户的检索结果缓存。
     * 知识内容变更(如新上传文件)后调用,避免旧缓存污染新检索。
     */
    void invalidate(Long userId);
}
