package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface LearningAttemptMapper {
    boolean schemaAvailable();
    int insert(@Param("attempt") LearningAnswerAttempt attempt, @Param("userId") Long userId);
    LearningAnswerAttempt selectByRequest(@Param("recordId") Long recordId, @Param("userId") Long userId,
                                         @Param("requestId") String requestId);
    List<LearningAnswerAttempt> selectRecent(@Param("recordId") Long recordId, @Param("userId") Long userId);
}
