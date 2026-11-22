package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.LearningAttemptDTO;
import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.LearningAttemptService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/learning/records")
public class LearningAttemptController {
    private final LearningAttemptService attempts;
    private final RateLimitService rate;
    public LearningAttemptController(LearningAttemptService attempts, RateLimitService rate) {
        this.attempts=attempts; this.rate=rate;
    }
    @GetMapping("/attempts/status")
    public Result<Boolean> status() { requireUser(); return Result.success(attempts.available()); }
    @GetMapping("/{id}/attempts")
    public Result<List<LearningAnswerAttempt>> list(@PathVariable Long id) {
        requireUser(); return Result.success(attempts.list(id));
    }
    @PostMapping("/{id}/attempts")
    public Result<LearningAnswerAttempt> save(@PathVariable Long id, @RequestBody(required=false) LearningAttemptDTO dto) {
        requireUser();
        if (dto==null) throw new BusinessException("请提供本次回答与请求标识");
        rate.check(UserContext.getUserId(),"learning-attempt",10);
        return Result.success(attempts.save(id,dto.getRequestId(),dto.getAnswer()));
    }
    private void requireUser() {
        if (UserContext.getUserId()==null || UserContext.getUsername()==null) throw new BusinessException("请先登录");
    }
}
