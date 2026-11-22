package com.yansheng.aiknowledgebase.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LearningCriteriaMapper {
    boolean schemaAvailable();
    String selectByRecord(@Param("recordId") Long recordId, @Param("userId") Long userId);
    int insert(@Param("recordId") Long recordId, @Param("userId") Long userId, @Param("criteria") String criteria);
}
