package com.yansheng.aiknowledgebase.mapper;
import com.yansheng.aiknowledgebase.entity.LearningFeedbackHistoryEntity;
import org.apache.ibatis.annotations.*;
@Mapper
public interface LearningFeedbackHistoryMapper {
    boolean schemaAvailable();
    LearningFeedbackHistoryEntity selectOwned(@Param("recordId") Long recordId,@Param("userId") Long userId);
    int claim(@Param("recordId") Long recordId,@Param("userId") Long userId,@Param("requestId") String requestId,@Param("inputHash") String inputHash);
    int complete(@Param("recordId") Long recordId,@Param("userId") Long userId,@Param("requestId") String requestId,@Param("inputHash") String inputHash,@Param("result") String result);
    int markUnknown(@Param("recordId") Long recordId,@Param("userId") Long userId,@Param("requestId") String requestId);
    int setQuestioned(@Param("recordId") Long recordId,@Param("userId") Long userId,@Param("questioned") boolean questioned);
}
