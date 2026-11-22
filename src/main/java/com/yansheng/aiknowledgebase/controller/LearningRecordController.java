package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.LearningRecordAnswerDTO;
import com.yansheng.aiknowledgebase.dto.LearningRecordCreateDTO;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.LearningRecordService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordStatusVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Optional records endpoints; all learning facts originate from server-owned question snapshots. */
@RestController
@RequestMapping("/api/learning/records")
public class LearningRecordController {
    private final LearningRecordService learning;
    private final RateLimitService rate;
    private final ChatQuotaService quota;

    public LearningRecordController(LearningRecordService learning, RateLimitService rate, ChatQuotaService quota) {
        this.learning = learning; this.rate = rate; this.quota = quota;
    }

    @GetMapping("/status")
    public Result<LearningRecordStatusVO> status() {
        requireUser();
        return Result.success(learning.status());
    }

    @PostMapping
    public Result<LearningRecordVO> create(@RequestBody(required = false) LearningRecordCreateDTO dto) {
        requireUser();
        if (dto == null || dto.getNodeId() == null || dto.getNodeId() <= 0) {
            throw new BusinessException("请选择有效章节");
        }
        learning.requireAvailable();
        rate.check(UserContext.getUserId(), "chat", 10);
        quota.check(UserContext.getUserId(), UserContext.getUsername());
        return Result.success(learning.create(dto.getNodeId()));
    }

    @GetMapping
    public Result<List<LearningRecordVO>> list(@RequestParam(required = false) Long fileId) {
        requireUser();
        return Result.success(learning.list(fileId));
    }

    @GetMapping("/{id}")
    public Result<LearningRecordVO> get(@PathVariable Long id) {
        requireUser();
        return Result.success(learning.get(id));
    }

    @PutMapping("/{id}/answer")
    public Result<LearningRecordVO> answer(@PathVariable Long id,
                                          @RequestBody(required = false) LearningRecordAnswerDTO dto) {
        requireUser();
        if (dto == null || dto.getAnswer() == null || dto.getAnswer().isBlank() || dto.getAnswer().length() > 4000) {
            throw new BusinessException("回答不能为空且最多 4000 字");
        }
        return Result.success(learning.saveAnswer(id, dto.getAnswer()));
    }

    @PostMapping("/{id}/reveal")
    public Result<LearningRecordVO> reveal(@PathVariable Long id) {
        requireUser();
        return Result.success(learning.reveal(id));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        requireUser();
        learning.delete(id);
        return Result.success();
    }

    private void requireUser() {
        if (UserContext.getUserId() == null || UserContext.getUsername() == null) throw new BusinessException("请先登录");
    }
}
