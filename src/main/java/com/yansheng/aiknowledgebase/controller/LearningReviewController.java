package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.service.LearningReviewService;
import com.yansheng.aiknowledgebase.vo.LearningReviewItemVO;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/learning/review")
public class LearningReviewController {
    private final LearningReviewService review;
    public LearningReviewController(LearningReviewService review) { this.review = review; }
    @GetMapping
    public Result<List<LearningReviewItemVO>> list() { return Result.success(review.list()); }
}
