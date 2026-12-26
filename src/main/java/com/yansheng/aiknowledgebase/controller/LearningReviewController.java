package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.LearningReviewRateDTO;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.LearningReviewScheduleService;
import com.yansheng.aiknowledgebase.service.LearningReviewService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningReviewItemVO;
import com.yansheng.aiknowledgebase.vo.LearningReviewScheduleVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/learning/review")
public class LearningReviewController {
    private final LearningReviewService review;
    private LearningReviewScheduleService scheduleService;

    public LearningReviewController(LearningReviewService review) { this.review = review; }

    @Autowired(required = false)
    public void setScheduleService(LearningReviewScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping
    public Result<List<LearningReviewItemVO>> list() { return Result.success(review.list()); }

    @PostMapping("/{recordId}/rate")
    public Result<LearningReviewScheduleVO> rate(@PathVariable Long recordId,
                                                 @RequestBody(required = false) LearningReviewRateDTO dto) {
        if (UserContext.getUserId() == null || UserContext.getUsername() == null) {
            throw new BusinessException("请先登录");
        }
        if (recordId == null || recordId <= 0) {
            throw new BusinessException("请选择有效学习记录");
        }
        if (dto == null || dto.getRating() == null || dto.getRating().isBlank()) {
            throw new BusinessException("请提供复习评分");
        }
        if (scheduleService == null) {
            throw new BusinessException("动态复习调度尚未启用，请先完成独立数据库迁移");
        }
        return Result.success(scheduleService.rate(recordId, dto.getRating()));
    }
}
