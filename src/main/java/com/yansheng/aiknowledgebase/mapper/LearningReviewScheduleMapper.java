package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.LearningReviewScheduleEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;

@Mapper
public interface LearningReviewScheduleMapper {
    boolean schemaAvailable();

    LearningReviewScheduleEntity selectOwnedByRecord(@Param("recordId") Long recordId,
                                                     @Param("userId") Long userId);

    int upsertOwned(@Param("recordId") Long recordId,
                    @Param("userId") Long userId,
                    @Param("easeFactor") BigDecimal easeFactor,
                    @Param("intervalDays") int intervalDays,
                    @Param("repetitions") int repetitions,
                    @Param("lastRating") String lastRating);
}
