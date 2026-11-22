package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.exception.IndexingFailureException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.IndexingService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CancellationException;

@Service
public class IndexingServiceImpl implements IndexingService {

    private static final Logger log = LoggerFactory.getLogger(IndexingServiceImpl.class);

    /**
     * 每批向量化的切片数:批量接口一次请求处理一批,大幅减少网络往返。
     * (Spring AI 内部会再按模型 API 限制自动拆分,此处只是控制单次组装量)
     */
    private final int batchSize;

    private final EmbeddingService embeddingService;
    private final VectorStoreService vectorStoreService;
    private final ChunkMapper chunkMapper;

    public IndexingServiceImpl(
            EmbeddingService embeddingService,
            VectorStoreService vectorStoreService,
            ChunkMapper chunkMapper,
            @Value("${indexing.batch-size:20}") int batchSize) {
        this.embeddingService = embeddingService;
        this.vectorStoreService = vectorStoreService;
        this.chunkMapper = chunkMapper;
        this.batchSize = batchSize;
    }

    // 注意：这里不加 @Transactional
    // 原因：DashVector 插入是外部网络调用，不能和 MySQL 事务绑在一起
    // 参考之前 OSS 的教训：数据库事务管不了外部资源的回滚
    @Override
    public void indexChunks(Long fileId, List<ChunkEntity> chunkList) {
        indexChunks(fileId, chunkList, () -> {});
    }

    @Override
    public void indexChunks(Long fileId, List<ChunkEntity> chunkList, Runnable checkActive) {
        if (fileId == null) {
            throw new IllegalArgumentException("fileId不能为空");
        }

        if (chunkList == null || chunkList.isEmpty()) {
            throw new IllegalArgumentException("chunkList不能为空");
        }

        for (ChunkEntity chunk : chunkList) {
            if (chunk == null || chunk.getId() == null) {
                throw new IndexingFailureException("切片缺少ID，索引未完成，fileId=" + fileId);
            }
        }
        int successCount = 0;
        int failCount = 0;

        // 分批处理:每批 批量向量化 + 批量入库(一次 HTTP 往返),失败回退逐条,继续尝试其他 chunk，最终有任何失败则整体失败
        for (int from = 0; from < chunkList.size(); from += batchSize) {
            checkActive.run();
            List<ChunkEntity> batch = chunkList.subList(from, Math.min(from + batchSize, chunkList.size()));

            List<ChunkEntity> valid = batch;

            try {
                List<String> texts = valid.stream().map(ChunkEntity::getContent).toList();
                List<float[]> vectors = embeddingService.embedBatch(texts);
                checkActive.run();
                vectorStoreService.insertBatch(fileId, valid, vectors);
                successCount += valid.size();
                log.info("批量索引成功，fileId={}, batchSize={}", fileId, valid.size());
            } catch (CancellationException cancelled) {
                throw cancelled;
            } catch (Exception e) {
                // 批量失败(如单条文本触发 API 校验) → 回退逐条索引,继续尝试其他切片，最终统一判断完整性
                log.warn("批量索引失败，回退逐条索引，fileId={}, batchSize={}, error={}",
                        fileId, valid.size(), e.getMessage());
                for (ChunkEntity chunk : valid) {
                    checkActive.run();
                    try {
                        float[] vector = embeddingService.embed(chunk.getContent());
                        checkActive.run();
                        vectorStoreService.insert(chunk.getId(), fileId, chunk.getContent(), vector);
                        successCount++;
                    } catch (CancellationException cancelled) {
                        throw cancelled;
                    } catch (Exception ex) {
                        log.error("Chunk索引失败，chunkId={}, error={}",
                                chunk.getId(), ex.getMessage(), ex);
                        failCount++;
                    }
                }
            }
        }

        if (failCount > 0) {
            throw new IndexingFailureException("向量索引未完成，fileId=" + fileId
                    + "，成功=" + successCount + "，失败=" + failCount);
        }
        checkActive.run();
        verifyIndexed(fileId, chunkList);
        log.info("索引完成，fileId={}, 成功={}", fileId, successCount);
    }

    /** 按 chunk ID 精确回查完整性；无法确认或缺失都不能向上游报告完成。 */
    private void verifyIndexed(Long fileId, List<ChunkEntity> chunkList) {
        List<Long> ids = chunkList.stream().map(ChunkEntity::getId).toList();
        final int actual;
        try {
            actual = vectorStoreService.countExisting(ids);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Exception e) {
            throw new IndexingFailureException("无法确认向量索引完整性，fileId=" + fileId, e);
        }
        if (actual != ids.size()) {
            throw new IndexingFailureException("向量索引不完整，fileId=" + fileId
                    + "，期望=" + ids.size() + "，实际=" + actual);
        }
    }

    @Override
    public void reindexFile(Long fileId) {
        if (fileId == null) {
            throw new IllegalArgumentException("fileId不能为空");
        }
        List<ChunkEntity> chunks = chunkMapper.selectByFileId(fileId);
        if (chunks == null || chunks.isEmpty()) {
            throw new IndexingFailureException("没有已保存切片，无法重试索引，fileId=" + fileId);
        }
        log.info("重建索引开始, fileId={}, chunkCount={}", fileId, chunks.size());
        // 按 chunk ID upsert：重跑会覆盖已有向量并补齐缺失项
        indexChunks(fileId, chunks);
    }
}
