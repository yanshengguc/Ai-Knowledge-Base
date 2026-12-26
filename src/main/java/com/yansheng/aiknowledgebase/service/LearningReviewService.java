package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningReviewItemVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class LearningReviewService {
    private final LearningAttemptService attempts;
    private final LearningRecordMapper records;
    private LearningReviewScheduleService scheduleService;

    public LearningReviewService(LearningAttemptService attempts, LearningRecordMapper records) {
        this.attempts = attempts; this.records = records;
    }

    @Autowired(required = false)
    public void setScheduleService(LearningReviewScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    public List<LearningReviewItemVO> list() {
        if (UserContext.getUserId() == null || UserContext.getUsername() == null)
            throw new BusinessException("请先登录");
        if (!attempts.available()) throw new BusinessException("复习尚未启用，请先完成学习记录与再次回答的数据库准备");
        Long userId = UserContext.getUserId();
        boolean useSchedule = scheduleService != null && scheduleService.available();
        List<LearningReviewItemVO> items = useSchedule
                ? records.selectDueReviewsWithSchedule(userId)
                : records.selectDueReviews(userId);
        if (items == null) {
            return List.of();
        }
        for (LearningReviewItemVO item : items) {
            if (item != null) {
                item.setScheduleAvailable(useSchedule);
            }
        }
        return items;
    }
}
