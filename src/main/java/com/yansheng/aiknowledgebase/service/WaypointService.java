package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.dto.WaypointCreateDTO;
import com.yansheng.aiknowledgebase.dto.WaypointUpdateDTO;
import com.yansheng.aiknowledgebase.vo.WaypointVO;

import java.util.List;

public interface WaypointService {

    boolean isAvailable();

    List<WaypointVO> list(Long fileId, Long knowledgeId, String tag, String keyword);

    WaypointVO create(WaypointCreateDTO dto);

    WaypointVO update(Long id, WaypointUpdateDTO dto);

    void delete(Long id);
}
