package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.dto.LearningSelfCheckDTO;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.LearningSelfCheckService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningSelfCheckVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/learning")
public class LearningController {
    private final LearningSelfCheckService learningService;
    private final RateLimitService rateLimitService;
    private final ChatQuotaService chatQuotaService;

    public LearningController(LearningSelfCheckService learningService, RateLimitService rateLimitService,
                              ChatQuotaService chatQuotaService) {
        this.learningService = learningService;
        this.rateLimitService = rateLimitService;
        this.chatQuotaService = chatQuotaService;
    }

    @PostMapping("/self-check")
    public Result<LearningSelfCheckVO> selfCheck(@RequestBody(required = false) LearningSelfCheckDTO dto) {
        Long userId = UserContext.getUserId();
        String username = UserContext.getUsername();
        if (userId == null || username == null) {
            throw new BusinessException("请先登录");
        }
        if (dto == null || dto.getNodeId() == null || dto.getNodeId() <= 0) {
            throw new BusinessException("请选择有效章节");
        }
        // Shared bucket and daily usage prevent bypassing chat spending controls through this endpoint.
        rateLimitService.check(userId, "chat", 10);
        chatQuotaService.check(userId, username);
        return Result.success(learningService.generate(dto.getNodeId()));
    }
}
