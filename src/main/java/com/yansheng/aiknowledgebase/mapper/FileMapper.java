package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.FileEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Mapper
public interface FileMapper {
void saveFile(FileEntity file);
List<FileEntity> selectFileByKnowledgeId(Long knowledgeId);
/** 更新处理状态;FAILED 时 errorMsg 带失败原因(截断由调用方负责),SUCCESS 传 null 清空 */
int updateStatus(@Param("id") Long id, @Param("status") String status, @Param("errorMsg") String errorMsg);
    FileEntity selectById(@Param("id") Long id);
    int deleteByKnowledgeId(Long knowledgeId);

    int deleteById(@Param("id") Long id);

    /** 查询某用户拥有的全部文件 id(用于向量检索按用户隔离的 filter) */
    List<Long> selectFileIdsByUserId(Long userId);

    /** 查询某用户在指定知识条目集合下的全部文件 id(用于限定书目检索隔离) */
    List<Long> selectFileIdsByUserIdAndKnowledgeIds(@Param("userId") Long userId,
                                                  @Param("knowledgeIds") List<Long> knowledgeIds);

    /** 取任意一条文件(测试防御式取数用,不依赖固定 id 的历史数据) */
    @org.apache.ibatis.annotations.Select("SELECT * FROM knowledge_file LIMIT 1")
    FileEntity selectFirstFile();

    /** 按用户统计文件处理状态分布(GROUP BY status) */
    List<java.util.Map<String, Object>> selectStatusSummaryByUserId(Long userId);

    /** B-104 服务端分页:按知识 id 计数 */
    long countByKnowledgeId(@Param("knowledgeId") Long knowledgeId);

    /** B-104 服务端分页:按知识 id 取一页(ORDER BY id 保证翻页顺序稳定) */
    List<FileEntity> selectPageByKnowledgeId(@Param("knowledgeId") Long knowledgeId,
                                             @Param("limit") int limit, @Param("offset") long offset);
    int hasFailureStageColumn();
    List<FileEntity> selectFailureStages(@Param("ids") List<Long> ids);
    FileEntity selectForUpdate(@Param("id") Long id);
    Long lockCleanupParent(@Param("knowledgeId") Long knowledgeId, @Param("userId") Long userId);
    List<FileEntity> lockCleanupFiles(@Param("knowledgeId") Long knowledgeId);
    int claimCleanup(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId, @Param("expectedStatus") String expectedStatus,
                     @Param("withStage") boolean withStage, @Param("withRecovery") boolean withRecovery);
    int claimTerminal(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId, @Param("expectedStatus") String expectedStatus);
    int finishClaim(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId,
                    @Param("expectedStage") String expectedStage, @Param("withStage") boolean withStage,
                    @Param("status") String status, @Param("errorMsg") String errorMsg, @Param("failureStage") String failureStage);
    int updateStatusWithStage(@Param("id") Long id, @Param("status") String status,
                             @Param("errorMsg") String errorMsg, @Param("failureStage") String failureStage);
    int claimTerminalClearingRecovery(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId,
                                      @Param("expectedStatus") String expectedStatus);
    boolean hasSavedChunks(@Param("id") Long id);
    boolean hasRetryRecoveryColumns();
    List<FileEntity> selectRetryRecoveryMetadata(@Param("ids") List<Long> ids, @Param("userId") Long userId);
    Long lockRetryOwner(@Param("userId") Long userId, @Param("knowledgeId") Long knowledgeId);
    int claimRetryRecovery(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId,
                           @Param("userId") Long userId, @Param("previousToken") String previousToken,
                           @Param("token") String token, @Param("leaseSeconds") int leaseSeconds);
    int renewRetryRecovery(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId,
                           @Param("userId") Long userId, @Param("token") String token,
                           @Param("leaseSeconds") int leaseSeconds);
    int finishRetryRecovery(@Param("id") Long id, @Param("knowledgeId") Long knowledgeId,
                            @Param("userId") Long userId, @Param("token") String token,
                            @Param("status") String status, @Param("errorMsg") String errorMsg);
}
