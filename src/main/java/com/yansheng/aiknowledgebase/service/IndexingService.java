package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;

import java.util.List;

public interface IndexingService {
    /** 全部切片ID有效、写入成功且按ID回读完整才正常返回；无法确认时抛异常。 */
    void indexChunks(Long fileId, List<ChunkEntity> chunkList);

    /** Saved-chunk worker compatibility overload; production implementation checks each provider boundary. */
    default void indexChunks(Long fileId, List<ChunkEntity> chunks, Runnable checkActive) {
        indexChunks(fileId, chunks);
    }

    /**
     * 重建某个文件的向量索引；无已保存切片或索引无法确认完整时抛异常。
     * 按 chunk ID upsert：重跑会覆盖已有向量并补齐缺失项。
     */
    void reindexFile(Long fileId);
}