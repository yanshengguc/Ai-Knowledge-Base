package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningReviewItemVO;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class LearningReviewService {
    private final LearningAttemptService attempts;
    private final LearningRecordMapper records;
    public LearningReviewService(LearningAttemptService attempts, LearningRecordMapper records) {
        this.attempts = attempts; this.records = records;
    }
    public List<LearningReviewItemVO> list() {
        if (UserContext.getUserId() == null || UserContext.getUsername() == null)
            throw new BusinessException("请先登录");
        if (!attempts.available()) throw new BusinessException("复习尚未启用，请先完成学习记录与再次回答的数据库准备");
        return records.selectDueReviews(UserContext.getUserId());
    }
}
