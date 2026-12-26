package com.yansheng.aiknowledgebase.vo;

import lombok.Getter;
import lombok.Setter;

/**
 * 检索透明元数据:记录各召回通道命中数、重排/树路由/缓存状态、书目范围数、耗时与改写问句。
 */
@Getter
@Setter
public class RetrievalMeta {
    private int vectorHits;
    private int bm25Hits;
    private boolean reranked;
    private int treeBoostHits;
    private int finalCount;
    private boolean cacheHit;
    private int scopedCount;
    private long elapsedMs;
    private String rewrittenQuery;

    public RetrievalMeta() {
    }

    public RetrievalMeta(int vectorHits, int bm25Hits, boolean reranked, int treeBoostHits,
                         int finalCount, boolean cacheHit, int scopedCount, long elapsedMs,
                         String rewrittenQuery) {
        this.vectorHits = vectorHits;
        this.bm25Hits = bm25Hits;
        this.reranked = reranked;
        this.treeBoostHits = treeBoostHits;
        this.finalCount = finalCount;
        this.cacheHit = cacheHit;
        this.scopedCount = scopedCount;
        this.elapsedMs = elapsedMs;
        this.rewrittenQuery = rewrittenQuery;
    }
}
