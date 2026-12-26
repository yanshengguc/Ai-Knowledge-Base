package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningProfileMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningProfileVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * 个人研习薄弱点与掌握度画像只读聚合服务。
 * 按表可用性多层优雅降级，不因未迁移可选表而抛出 500。
 */
@Service
@Slf4j
public class LearningProfileService {
    private static final String DEFAULT_CATEGORY = "未分类";

    private final LearningProfileMapper profileMapper;
    private final LearningRecordMapper recordMapper;
    private final LearningReviewScheduleMapper scheduleMapper;

    public LearningProfileService(LearningProfileMapper profileMapper,
                                  LearningRecordMapper recordMapper) {
        this(profileMapper, recordMapper, null);
    }

    @Autowired
    public LearningProfileService(LearningProfileMapper profileMapper,
                                  LearningRecordMapper recordMapper,
                                  @Nullable LearningReviewScheduleMapper scheduleMapper) {
        this.profileMapper = profileMapper;
        this.recordMapper = recordMapper;
        this.scheduleMapper = scheduleMapper;
    }

    public LearningProfileVO profile() {
        Long userId = requireUser();
        List<LearningProfileVO.BookStatVO> ownedBooks = safeBooks(userId);
        if (!probe(recordMapper == null ? null : recordMapper::schemaAvailable, "learning_record")) {
            return buildDegradedProfile(ownedBooks);
        }
        boolean withAttempt = probe(profileMapper == null ? null : profileMapper::attemptSchemaAvailable,
                "learning_answer_attempt");
        boolean withSchedule = probe(scheduleMapper == null ? null : scheduleMapper::schemaAvailable,
                "learning_review_schedule");

        try {
            List<LearningProfileVO.BookStatVO> stats = profileMapper.selectBookRecordStats(userId, withAttempt, withSchedule);
            List<LearningProfileVO.WeakChapterVO> weakChapters = profileMapper.selectWeakChapters(userId, withAttempt, withSchedule);
            return assembleProfile(ownedBooks, stats, weakChapters, withSchedule);
        } catch (DataAccessException failure) {
            log.warn("学习画像聚合查询失败，降级返回基础画像: userId={}, error={}",
                    userId, failure.getClass().getSimpleName());
            return buildDegradedProfile(ownedBooks);
        }
    }

    private Long requireUser() {
        Long userId = UserContext.getUserId();
        String username = UserContext.getUsername();
        if (userId == null || userId <= 0 || username == null) {
            throw new BusinessException("请先登录");
        }
        return userId;
    }

    private List<LearningProfileVO.BookStatVO> safeBooks(Long userId) {
        if (profileMapper == null) {
            return List.of();
        }
        try {
            List<LearningProfileVO.BookStatVO> raw = profileMapper.selectOwnedBooks(userId);
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            List<LearningProfileVO.BookStatVO> copies = new ArrayList<>(raw.size());
            for (LearningProfileVO.BookStatVO row : raw) {
                if (row == null) {
                    continue;
                }
                LearningProfileVO.BookStatVO book = new LearningProfileVO.BookStatVO();
                book.setKnowledgeId(row.getKnowledgeId());
                book.setTitle(row.getTitle());
                book.setCategory(row.getCategory());
                book.setRecordCount(0);
                book.setAnsweredCount(0);
                book.setMasteredCount(0);
                book.setDueCount(0);
                book.setWeakCount(0);
                book.setMasteryRate(0.0);
                copies.add(book);
            }
            return copies;
        } catch (DataAccessException failure) {
            log.warn("学习画像查询用户书目失败: userId={}, error={}", userId, failure.getClass().getSimpleName());
            return List.of();
        }
    }

    private boolean probe(BooleanSupplier supplier, String tableName) {
        if (supplier == null) {
            return false;
        }
        try {
            return supplier.getAsBoolean();
        } catch (DataAccessException failure) {
            log.warn("学习画像表探测不可用，已降级: table={}, error={}",
                    tableName, failure.getClass().getSimpleName());
            return false;
        }
    }

    private LearningProfileVO buildDegradedProfile(List<LearningProfileVO.BookStatVO> books) {
        LearningProfileVO vo = new LearningProfileVO();
        vo.setRecordsAvailable(false);
        vo.setScheduleEnabled(false);
        vo.setTotalBooks(books.size());
        vo.setTotalRecords(0);
        vo.setAnsweredCount(0);
        vo.setMasteredCount(0);
        vo.setDueCount(0);
        vo.setWeakCount(0);
        vo.setOverallMasteryRate(0.0);
        vo.setBooks(books);
        vo.setCategories(aggregateCategories(books));
        vo.setWeakChapters(List.of());
        return vo;
    }

    private LearningProfileVO assembleProfile(List<LearningProfileVO.BookStatVO> books,
                                              List<LearningProfileVO.BookStatVO> stats,
                                              List<LearningProfileVO.WeakChapterVO> weakChapters,
                                              boolean scheduleEnabled) {
        Map<Long, LearningProfileVO.BookStatVO> statsByKnowledge = new LinkedHashMap<>();
        if (stats != null) {
            for (LearningProfileVO.BookStatVO stat : stats) {
                if (stat != null && stat.getKnowledgeId() != null) {
                    statsByKnowledge.put(stat.getKnowledgeId(), stat);
                }
            }
        }

        int totalRecords = 0;
        int answeredCount = 0;
        int masteredCount = 0;
        int dueCount = 0;
        int weakCount = 0;

        for (LearningProfileVO.BookStatVO book : books) {
            LearningProfileVO.BookStatVO stat = statsByKnowledge.get(book.getKnowledgeId());
            if (stat != null) {
                book.setRecordCount(stat.getRecordCount());
                book.setAnsweredCount(stat.getAnsweredCount());
                book.setMasteredCount(stat.getMasteredCount());
                book.setDueCount(stat.getDueCount());
                book.setWeakCount(stat.getWeakCount());
            }
            book.setMasteryRate(computeRate(book.getMasteredCount(), book.getRecordCount()));
            totalRecords += book.getRecordCount();
            answeredCount += book.getAnsweredCount();
            masteredCount += book.getMasteredCount();
            dueCount += book.getDueCount();
            weakCount += book.getWeakCount();
        }

        LearningProfileVO vo = new LearningProfileVO();
        vo.setRecordsAvailable(true);
        vo.setScheduleEnabled(scheduleEnabled);
        vo.setTotalBooks(books.size());
        vo.setTotalRecords(totalRecords);
        vo.setAnsweredCount(answeredCount);
        vo.setMasteredCount(masteredCount);
        vo.setDueCount(dueCount);
        vo.setWeakCount(weakCount);
        vo.setOverallMasteryRate(computeRate(masteredCount, totalRecords));
        vo.setBooks(books);
        vo.setCategories(aggregateCategories(books));
        vo.setWeakChapters(weakChapters == null ? List.of() : weakChapters);
        return vo;
    }

    private static List<LearningProfileVO.CategoryStatVO> aggregateCategories(List<LearningProfileVO.BookStatVO> books) {
        Map<String, LearningProfileVO.CategoryStatVO> grouped = new LinkedHashMap<>();
        for (LearningProfileVO.BookStatVO book : books) {
            String rawCategory = book.getCategory();
            String category = (rawCategory == null || rawCategory.isBlank())
                    ? DEFAULT_CATEGORY
                    : rawCategory.trim();
            LearningProfileVO.CategoryStatVO cat = grouped.computeIfAbsent(category, key -> {
                LearningProfileVO.CategoryStatVO created = new LearningProfileVO.CategoryStatVO();
                created.setCategory(key);
                return created;
            });
            cat.setBookCount(cat.getBookCount() + 1);
            cat.setRecordCount(cat.getRecordCount() + book.getRecordCount());
            cat.setMasteredCount(cat.getMasteredCount() + book.getMasteredCount());
            cat.setDueCount(cat.getDueCount() + book.getDueCount());
            cat.setWeakCount(cat.getWeakCount() + book.getWeakCount());
        }
        for (LearningProfileVO.CategoryStatVO cat : grouped.values()) {
            cat.setMasteryRate(computeRate(cat.getMasteredCount(), cat.getRecordCount()));
        }
        return new ArrayList<>(grouped.values());
    }

    private static double computeRate(int masteredCount, int totalCount) {
        if (totalCount <= 0) {
            return 0.0;
        }
        return Math.round(masteredCount * 1000.0 / totalCount) / 10.0;
    }
}
