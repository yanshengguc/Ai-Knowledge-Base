package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.vo.LearningProfileVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface LearningProfileMapper {
    boolean attemptSchemaAvailable();

    List<LearningProfileVO.BookStatVO> selectOwnedBooks(@Param("userId") Long userId);

    List<LearningProfileVO.BookStatVO> selectBookRecordStats(@Param("userId") Long userId,
                                                             @Param("withAttempt") boolean withAttempt,
                                                             @Param("withSchedule") boolean withSchedule);

    List<LearningProfileVO.WeakChapterVO> selectWeakChapters(@Param("userId") Long userId,
                                                             @Param("withAttempt") boolean withAttempt,
                                                             @Param("withSchedule") boolean withSchedule);
}
