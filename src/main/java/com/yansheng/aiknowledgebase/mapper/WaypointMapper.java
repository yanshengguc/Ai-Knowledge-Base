package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.WaypointEntity;
import com.yansheng.aiknowledgebase.vo.WaypointVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface WaypointMapper {

    boolean schemaAvailable();

    int insert(@Param("wp") WaypointEntity wp);

    WaypointVO selectOwnedById(@Param("id") Long id, @Param("userId") Long userId);

    List<WaypointVO> selectByUser(
            @Param("userId") Long userId,
            @Param("fileId") Long fileId,
            @Param("knowledgeId") Long knowledgeId,
            @Param("tag") String tag,
            @Param("keyword") String keyword
    );

    int updateOwned(@Param("wp") WaypointEntity wp, @Param("userId") Long userId);

    int deleteOwned(@Param("id") Long id, @Param("userId") Long userId);

    List<Map<String, Object>> countByFileForUser(@Param("userId") Long userId);

    List<Map<String, Object>> countByKnowledgeForUser(@Param("userId") Long userId);
}
