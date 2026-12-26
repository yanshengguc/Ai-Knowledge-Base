package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.entity.LearningReviewScheduleEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningReviewScheduleVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Set;

/**
 * Optional SM-2 spaced repetition scheduling per learning record.
 * Degrades cleanly to 24h fixed interval when the schedule table has not been migrated.
 */
@Service
@Slf4j
public class LearningReviewScheduleService {
    private static final BigDecimal DEFAULT_EASE = new BigDecimal("2.50");
    private static final BigDecimal MIN_EASE = new BigDecimal("1.30");
    private static final BigDecimal MAX_EASE = new BigDecimal("3.00");
    private static final BigDecimal AGAIN_EASE_DELTA = new BigDecimal("0.20");
    private static final BigDecimal HARD_EASE_DELTA = new BigDecimal("0.15");
    private static final BigDecimal EASY_EASE_DELTA = new BigDecimal("0.15");
    private static final BigDecimal HARD_INTERVAL_FACTOR = new BigDecimal("1.2");
    private static final BigDecimal EASY_INTERVAL_FACTOR = new BigDecimal("1.3");
    private static final int MAX_INTERVAL_DAYS = 365;
    private static final int RATE_LIMIT_PER_MINUTE = 20;
    private static final Set<String> VALID_RATINGS = Set.of("again", "hard", "good", "easy");

    private final LearningReviewScheduleMapper scheduleMapper;
    private final LearningRecordMapper recordMapper;
    private RateLimitService rateLimitService;

    public LearningReviewScheduleService(LearningReviewScheduleMapper scheduleMapper,
                                         LearningRecordMapper recordMapper) {
        this.scheduleMapper = scheduleMapper;
        this.recordMapper = recordMapper;
    }

    @Autowired(required = false)
    public void setRateLimitService(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    public record ScheduleComputation(BigDecimal easeFactor, int intervalDays, int repetitions, String rating) {}

    public boolean available() {
        if (scheduleMapper == null) {
            return false;
        }
        try {
            return scheduleMapper.schemaAvailable();
        } catch (DataAccessException failure) {
            log.warn("SM-2 复习调度结构不可用: {}", failure.getClass().getSimpleName());
            return false;
        }
    }

    public static ScheduleComputation computeNext(BigDecimal currentEase,
                                                    Integer currentInterval,
                                                    Integer currentReps,
                                                    String rating) {
        String normalized = normalizeRating(rating);
        BigDecimal ease = clampEase(currentEase == null ? DEFAULT_EASE : currentEase);
        int prevInterval = currentInterval == null ? 0 : Math.max(0, currentInterval);
        int prevReps = currentReps == null ? 0 : Math.max(0, currentReps);

        int nextInterval;
        int nextReps;
        BigDecimal nextEase;

        switch (normalized) {
            case "again" -> {
                nextReps = 0;
                nextInterval = 1;
                nextEase = clampEase(ease.subtract(AGAIN_EASE_DELTA));
            }
            case "hard" -> {
                nextReps = Math.max(1, prevReps);
                int baseInterval = Math.max(1, prevInterval);
                nextInterval = Math.max(1, roundHalfUp(BigDecimal.valueOf(baseInterval).multiply(HARD_INTERVAL_FACTOR)));
                nextEase = clampEase(ease.subtract(HARD_EASE_DELTA));
            }
            case "good" -> {
                if (prevReps == 0) {
                    nextInterval = 1;
                } else if (prevReps == 1) {
                    nextInterval = 3;
                } else if (prevReps == 2) {
                    nextInterval = 7;
                } else if (prevReps == 3) {
                    nextInterval = 15;
                } else {
                    int baseInterval = Math.max(1, prevInterval);
                    nextInterval = Math.max(1, roundHalfUp(BigDecimal.valueOf(baseInterval).multiply(ease)));
                }
                nextReps = prevReps + 1;
                nextEase = ease;
            }
            case "easy" -> {
                if (prevReps == 0) {
                    nextInterval = 4;
                } else {
                    int baseInterval = Math.max(1, prevInterval);
                    nextInterval = Math.max(4, roundHalfUp(
                            BigDecimal.valueOf(baseInterval).multiply(ease).multiply(EASY_INTERVAL_FACTOR)));
                }
                nextReps = prevReps + 1;
                nextEase = clampEase(ease.add(EASY_EASE_DELTA));
            }
            default -> throw new BusinessException("不支持的复习评分，仅允许 again/hard/good/easy");
        }

        nextInterval = Math.min(MAX_INTERVAL_DAYS, Math.max(1, nextInterval));
        return new ScheduleComputation(nextEase, nextInterval, nextReps, normalized);
    }

    public LearningReviewScheduleVO rate(Long recordId, String rating) {
        UserEntity currentUser = UserContext.get();
        Long userId = currentUser == null ? null : currentUser.getId();
        if (currentUser == null || userId == null || userId <= 0 || currentUser.getUsername() == null) {
            throw new BusinessException("请先登录");
        }
        if (recordId == null || recordId <= 0) {
            throw new BusinessException("请选择有效学习记录");
        }
        String normalizedRating = normalizeRating(rating);
        if (!available()) {
            throw new BusinessException("动态复习调度尚未启用，请先完成独立数据库迁移");
        }
        if (rateLimitService != null) {
            rateLimitService.check(userId, "learning-review-rate", RATE_LIMIT_PER_MINUTE);
        }

        final LearningRecordEntity record;
        final LearningReviewScheduleEntity existing;
        try {
            record = recordMapper == null ? null : recordMapper.selectById(recordId, userId);
            if (record == null) {
                throw new BusinessException("学习记录不存在或无权访问");
            }
            if (record.getAnswer() == null || record.getAnswer().isBlank() || record.getAnsweredAt() == null) {
                throw new BusinessException("请先保存首次回答后再进行复习自评");
            }
            existing = scheduleMapper.selectOwnedByRecord(recordId, userId);
        } catch (DataAccessException failure) {
            log.warn("读取复习调度记录失败: recordId={}, error={}", recordId, failure.getClass().getSimpleName());
            throw new BusinessException("复习调度暂不可用，请稍后重试");
        }

        ScheduleComputation next = computeNext(
                existing == null ? null : existing.getEaseFactor(),
                existing == null ? null : existing.getIntervalDays(),
                existing == null ? null : existing.getRepetitions(),
                normalizedRating
        );

        final LearningReviewScheduleEntity saved;
        try {
            scheduleMapper.upsertOwned(
                    recordId,
                    userId,
                    next.easeFactor(),
                    next.intervalDays(),
                    next.repetitions(),
                    next.rating()
            );
            saved = scheduleMapper.selectOwnedByRecord(recordId, userId);
        } catch (DataAccessException failure) {
            log.warn("保存复习调度失败: recordId={}, error={}", recordId, failure.getClass().getSimpleName());
            throw new BusinessException("复习调度保存失败，请稍后重试");
        }
        if (saved == null) {
            throw new BusinessException("未能确认复习调度已保存，请刷新后重试");
        }
        return toVO(saved);
    }

    private static String normalizeRating(String rating) {
        if (rating == null || rating.isBlank()) {
            throw new BusinessException("请提供有效的复习评分（again/hard/good/easy）");
        }
        String normalized = rating.trim().toLowerCase(Locale.ROOT);
        if (!VALID_RATINGS.contains(normalized)) {
            throw new BusinessException("不支持的复习评分，仅允许 again/hard/good/easy");
        }
        return normalized;
    }

    private static BigDecimal clampEase(BigDecimal ease) {
        BigDecimal scaled = ease.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(MIN_EASE) < 0) {
            return MIN_EASE;
        }
        if (scaled.compareTo(MAX_EASE) > 0) {
            return MAX_EASE;
        }
        return scaled;
    }

    private static int roundHalfUp(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP).intValue();
    }

    private static LearningReviewScheduleVO toVO(LearningReviewScheduleEntity entity) {
        LearningReviewScheduleVO vo = new LearningReviewScheduleVO();
        vo.setRecordId(entity.getRecordId());
        vo.setEaseFactor(entity.getEaseFactor());
        vo.setIntervalDays(entity.getIntervalDays());
        vo.setRepetitions(entity.getRepetitions());
        vo.setLastRating(entity.getLastRating());
        vo.setNextReviewAt(entity.getNextReviewAt());
        vo.setUpdatedAt(entity.getUpdatedAt());
        return vo;
    }
}
