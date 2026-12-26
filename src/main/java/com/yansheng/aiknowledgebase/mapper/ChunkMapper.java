package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ChunkMapper {
    int insertBatch(List<ChunkEntity> chunks);
    List<ChunkEntity> selectByFileId(Long fileId);
    int deleteByFileId(Long fileId);

    /** 切片引用溯源:按 chunkId 批量取切片元数据(chunkIndex 定位原文位置) */
    List<ChunkEntity> selectByIds(@Param("ids") List<Long> ids);

    /**
     * BM25 全文检索(混合检索的第二路,补向量检索对精确匹配/专有名词的短板)。
     * MySQL FULLTEXT + ngram 中文分词,按用户文件范围过滤。
     * score = MATCH 相关度(越大越相关,与向量距离的语义相反,只用于排序不用于阈值过滤)。
     */
    List<SearchResult> selectByFullText(@Param("userId") Long userId,
                                        @Param("query") String query,
                                        @Param("limit") int limit);

    /**
     * 限定文件范围的 BM25 全文检索(按用户与已校验文件集合严格隔离)。
     */
    List<SearchResult> selectByFullTextInFiles(@Param("userId") Long userId,
                                               @Param("query") String query,
                                               @Param("limit") int limit,
                                               @Param("fileIds") List<Long> fileIds);

    /**
     * B-114 Phase2 树路由补召回:按 chunkId 点查可直接组装成 SearchResult 的字段
     * (chunkId/fileId/content/chunkIndex;score 为 null,fileName 由检索出口 fillFileNames 统一补齐)。
     * 归属校验:knowledge_chunk.file_id → knowledge_file.knowledge_id → knowledge.user_id = #{userId},
     * 防止跨用户补召回。调用方保证 ids 非空。
     */
    List<SearchResult> selectSearchResultsByIds(@Param("userId") Long userId,
                                                @Param("ids") List<Long> ids);

    /**
     * P1-3 父子上下文回填:按 (file_id, chunk_index) 批量查询当前用户归属切片。
     * 经 knowledge_file + knowledge 校验归属,防止跨用户读取。
     */
    List<ChunkEntity> selectByFileChunkPairs(@Param("userId") Long userId,
                                             @Param("pairs") List<FileChunkPair> pairs);

    /** (fileId, chunkIndex) 复合查询键;同时提供 JavaBean getter 供 MyBatis OGNL 读取。 */
    record FileChunkPair(Long fileId, Integer chunkIndex) {
        public Long getFileId() {
            return fileId;
        }

        public Integer getChunkIndex() {
            return chunkIndex;
        }
    }
}
