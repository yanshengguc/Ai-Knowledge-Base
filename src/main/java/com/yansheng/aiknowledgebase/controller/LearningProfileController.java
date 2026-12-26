package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.LearningProfileService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningProfileVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/learning")
public class LearningProfileController {
    private final LearningProfileService profileService;

    public LearningProfileController(LearningProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/profile")
    public Result<LearningProfileVO> profile() {
        Long userId = UserContext.getUserId();
        String username = UserContext.getUsername();
        if (userId == null || userId <= 0 || username == null) {
            throw new BusinessException("请先登录");
        }
        return Result.success(profileService.profile());
    }
}
