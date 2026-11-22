package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.vo.LearningReviewItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface LearningRecordMapper {
    boolean schemaAvailable();
    int insert(@Param("record") LearningRecordEntity record);
    LearningRecordEntity selectById(@Param("id") Long id, @Param("userId") Long userId);
    List<LearningRecordEntity> selectRecent(@Param("userId") Long userId, @Param("fileId") Long fileId);
    List<LearningReviewItemVO> selectDueReviews(@Param("userId") Long userId);
    int saveAnswer(@Param("id") Long id, @Param("userId") Long userId, @Param("answer") String answer);
    int reveal(@Param("id") Long id, @Param("userId") Long userId);
    int delete(@Param("id") Long id, @Param("userId") Long userId);
}
