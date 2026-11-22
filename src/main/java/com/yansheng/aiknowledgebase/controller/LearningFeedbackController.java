package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.service.LearningFeedbackService;
import com.yansheng.aiknowledgebase.vo.LearningFeedbackVO;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/learning")
public class LearningFeedbackController {
    private final LearningFeedbackService feedback;
    public LearningFeedbackController(LearningFeedbackService feedback) { this.feedback=feedback; }
    @GetMapping("/feedback/status")
    public Result<Boolean> status() { return Result.success(feedback.available()); }
    @PostMapping("/records/{id}/feedback")
    public Result<LearningFeedbackVO> generate(@PathVariable Long id) { return Result.success(feedback.generate(id)); }
}
