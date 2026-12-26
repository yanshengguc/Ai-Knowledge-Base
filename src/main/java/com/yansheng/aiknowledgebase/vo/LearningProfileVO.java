package com.yansheng.aiknowledgebase.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 个人研习薄弱点与掌握度画像视图。
 */
@Data
public class LearningProfileVO {
    private boolean recordsAvailable;
    private boolean scheduleEnabled;
    private int totalBooks;
    private int totalRecords;
    private int answeredCount;
    private int masteredCount;
    private int dueCount;
    private int weakCount;
    private double overallMasteryRate;
    private List<BookStatVO> books = List.of();
    private List<CategoryStatVO> categories = List.of();
    private List<WeakChapterVO> weakChapters = List.of();

    @Data
    public static class BookStatVO {
        private Long knowledgeId;
        private String title;
        private String category;
        private int recordCount;
        private int answeredCount;
        private int masteredCount;
        private int dueCount;
        private int weakCount;
        private double masteryRate;
    }

    @Data
    public static class CategoryStatVO {
        private String category;
        private int bookCount;
        private int recordCount;
        private int masteredCount;
        private int dueCount;
        private int weakCount;
        private double masteryRate;
    }

    @Data
    public static class WeakChapterVO {
        private Long recordId;
        private Long knowledgeId;
        private String knowledgeTitle;
        private Long fileId;
        private String fileName;
        private Long nodeId;
        private String chapterTitle;
        private String question;
        private String reason;
        private BigDecimal easeFactor;
        private Integer intervalDays;
        private String lastRating;
        private LocalDateTime dueAt;
    }
}
