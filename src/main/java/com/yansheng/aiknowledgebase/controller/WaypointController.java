package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.WaypointCreateDTO;
import com.yansheng.aiknowledgebase.dto.WaypointUpdateDTO;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.WaypointService;
import com.yansheng.aiknowledgebase.vo.WaypointVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/waypoints")
public class WaypointController {

    private final WaypointService waypointService;

    public WaypointController(WaypointService waypointService) {
        this.waypointService = waypointService;
    }

    @GetMapping
    public Result<List<WaypointVO>> list(
            @RequestParam(required = false) Long fileId,
            @RequestParam(required = false) Long knowledgeId,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String keyword
    ) {
        return Result.success(waypointService.list(fileId, knowledgeId, tag, keyword));
    }

    @PostMapping
    public Result<WaypointVO> create(@Valid @RequestBody(required = false) WaypointCreateDTO dto) {
        if (dto == null) {
            throw new BusinessException("请求参数不能为空");
        }
        return Result.success(waypointService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<WaypointVO> update(@PathVariable Long id,
                                     @Valid @RequestBody(required = false) WaypointUpdateDTO dto) {
        if (id == null || id <= 0) {
            throw new BusinessException("跳转点ID无效");
        }
        if (dto == null) {
            throw new BusinessException("请求参数不能为空");
        }
        return Result.success(waypointService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException("跳转点ID无效");
        }
        waypointService.delete(id);
        return Result.success();
    }
}
