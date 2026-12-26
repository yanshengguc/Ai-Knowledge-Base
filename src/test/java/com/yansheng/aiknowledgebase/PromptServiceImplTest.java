package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.service.impl.PromptServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PromptServiceImplTest {

    private final PromptServiceImpl promptService = new PromptServiceImpl();

    @Test
    void shouldBuildPromptWithNumberedContext() {
        List<SearchResult> results = Arrays.asList(
                new SearchResult(1L, 1L, "  Spring Boot是一个快速开发框架  ", 0.10),
                new SearchResult(2L, 2L, "MyBatis是一个持久层框架", 0.20)
        );

        String prompt = promptService.buildPrompt("什么是Spring Boot？", results);

        // 验证编号存在
        assertTrue(prompt.contains("资料1：Spring Boot是一个快速开发框架"));
        assertTrue(prompt.contains("资料2：MyBatis是一个持久层框架"));
        // 验证trim生效，前后空格被去掉
        assertFalse(prompt.contains("  Spring Boot"));
        // 验证问题被拼进去
        assertTrue(prompt.contains("什么是Spring Boot？"));
    }

    @Test
    void shouldHandleEmptyResultsGracefully() {
        String prompt = promptService.buildPrompt("这是一个知识库外的问题", Collections.emptyList());

        assertTrue(prompt.contains("未检索到相关资料"));
        assertTrue(prompt.contains("这是一个知识库外的问题"));
    }

    @Test
    void shouldStopAppendingWhenAccumulatedLengthExceedsLimit() {
        // 模拟真实场景：每条约540字符（含扩展上下文），多条累积后超过MAX_CONTEXT_LENGTH=4500
        String normalChunk = "这是一段模拟真实切片长度的测试文本。".repeat(30); // 540字符

        List<SearchResult> results = Arrays.asList(
                new SearchResult(1L, 1L, normalChunk, 0.05),
                new SearchResult(2L, 2L, normalChunk, 0.10),
                new SearchResult(3L, 3L, normalChunk, 0.15),
                new SearchResult(4L, 4L, normalChunk, 0.20),
                new SearchResult(5L, 5L, normalChunk, 0.25),
                new SearchResult(6L, 6L, normalChunk, 0.30),
                new SearchResult(7L, 7L, normalChunk, 0.35),
                new SearchResult(8L, 8L, normalChunk, 0.40),
                new SearchResult(9L, 9L, normalChunk, 0.45),
                new SearchResult(10L, 10L, normalChunk, 0.50)
        );

        String prompt = promptService.buildPrompt("测试问题", results);

        // 验证最相关的资料1一定被保留
        assertTrue(prompt.contains("资料1："));
        assertFalse(prompt.contains("资料10："));
        // 验证没有超限太多（允许最后一条之前控制在4500上下 + 模板开销）
        assertTrue(prompt.length() < 5500);
    }

    @Test
    void shouldIncludeConversationHistoryInChatPrompt() {
        List<SearchResult> results = Collections.emptyList();
        List<Map<String, String>> history = Arrays.asList(
                Map.of("role", "user", "content", "我之前问过Spring是什么"),
                Map.of("role", "assistant", "content", "Spring是一个框架")
        );
        String prompt = promptService.buildChatPrompt("那MyBatis呢？", results, history);

        // 历史必须拼进 prompt(动态上下文)
        assertTrue(prompt.contains("对话历史"));
        assertTrue(prompt.contains("用户：我之前问过Spring是什么"));
        assertTrue(prompt.contains("助手：Spring是一个框架"));
        assertTrue(prompt.contains("那MyBatis呢？"));
    }

    @Test
    void shouldHandleEmptyHistory() {
        String prompt = promptService.buildChatPrompt("问题", Collections.emptyList(), Collections.emptyList());
        assertTrue(prompt.contains("问题"));
        assertFalse(prompt.contains("对话历史"));
    }

    @Test
    void shouldGuideCompactInlineCitationsWhenResultsPresent() {
        List<SearchResult> results = Arrays.asList(
                new SearchResult(1L, 1L, "Spring Boot 自动装配", 0.10),
                new SearchResult(2L, 2L, "MyBatis 映射器", 0.20)
        );
        String prompt = promptService.buildChatPrompt("原理是什么？", results, Collections.emptyList());

        assertTrue(prompt.contains("[1]"));
        assertTrue(prompt.contains("[2]"));
        assertTrue(prompt.contains("1~2"));
        assertTrue(prompt.contains("不要写[来源:资料N]"));
    }

    @Test
    void shouldForbidCitationMarkersWhenResultsEmpty() {
        String prompt = promptService.buildChatPrompt("无资料问题", Collections.emptyList(), Collections.emptyList());

        assertTrue(prompt.contains("未检索到参考资料"));
        assertTrue(prompt.contains("不要在回答中生成[1]"));
    }

    @Test
    void shouldPreferExpandedContentAndFallbackToContentWhenNullOrBlank() {
        SearchResult withExpanded = new SearchResult(1L, 1L, "原始核心切片", 0.10);
        withExpanded.setExpandedContent("  前文衔接\n原始核心切片\n后文衔接  ");

        SearchResult withoutExpanded = new SearchResult(2L, 2L, "普通切片正文", 0.20);
        withoutExpanded.setExpandedContent(null);

        SearchResult blankExpanded = new SearchResult(3L, 3L, "空白扩展回退正文", 0.30);
        blankExpanded.setExpandedContent("   ");

        String prompt = promptService.buildChatPrompt(
                "总结一下", List.of(withExpanded, withoutExpanded, blankExpanded), List.of());

        assertTrue(prompt.contains("资料1：前文衔接\n原始核心切片\n后文衔接"));
        assertTrue(prompt.contains("资料2：普通切片正文"));
        assertTrue(prompt.contains("资料3：空白扩展回退正文"));
    }
}
