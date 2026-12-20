package com.yansheng.aiknowledgebase.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WebSearchToolTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void execute_usesDeepSeekSearchByDefaultAndNormalizesResults() throws Exception {
        List<String> called = new ArrayList<>();
        String longSnippet = "这是一段超过一百五十个字符的测试摘要，用于验证结果精简截断逻辑是否正常工作。".repeat(6);
        WebSearchTool tool = new WebSearchTool(objectMapper) {
            @Override
            protected String callDeepSeekSearch(String query, int count) {
                called.add("deepseek:" + query + ":" + count);
                return """
                        {
                          "results": [
                            {
                              "rerank_score": 2.41,
                              "title": "Spring Boot 3.3 发布说明",
                              "url": "https://spring.io/blog/boot-3-3",
                              "snippet": "短摘要",
                              "summary": "官方长摘要内容"
                            },
                            {
                              "rerank_score": 1.85,
                              "title": "DeepSeek Search API",
                              "url": "https://api-docs.deepseek.com/",
                              "snippet": "%s",
                              "summary": ""
                            }
                          ]
                        }
                        """.formatted(longSnippet);
            }

            @Override
            protected String callBocha(String query, int count) {
                called.add("bocha:" + query + ":" + count);
                return "{\"data\":{\"webPages\":{\"value\":[]}}}";
            }
        };
        ReflectionTestUtils.setField(tool, "deepseekApiKey", "ds-test-key");
        ReflectionTestUtils.setField(tool, "bochaApiKey", "bocha-test-key");
        ReflectionTestUtils.setField(tool, "provider", "deepseek");

        String raw = tool.execute(Map.of("query", "Spring Boot 3.3", "count", 3));
        JsonNode root = objectMapper.readTree(raw);

        assertEquals(List.of("deepseek:Spring Boot 3.3:3"), called);
        assertEquals(2, root.path("total").asInt());
        assertEquals("Spring Boot 3.3 发布说明", root.path("results").get(0).path("name").asText());
        assertEquals("https://spring.io/blog/boot-3-3", root.path("results").get(0).path("url").asText());
        assertEquals("官方长摘要内容", root.path("results").get(0).path("summary").asText());
        assertEquals("DeepSeek Search API", root.path("results").get(1).path("name").asText());
        assertEquals(150, root.path("results").get(1).path("summary").asText().length());
    }

    @Test
    void execute_respectsExplicitBochaProvider() throws Exception {
        List<String> called = new ArrayList<>();
        WebSearchTool tool = new WebSearchTool(objectMapper) {
            @Override
            protected String callDeepSeekSearch(String query, int count) {
                called.add("deepseek");
                return "{\"results\":[]}";
            }

            @Override
            protected String callBocha(String query, int count) {
                called.add("bocha");
                return "{\"data\":{\"webPages\":{\"value\":[{\"name\":\"Bocha命中\",\"url\":\"https://example.com\",\"summary\":\"测试\"}]}}}";
            }
        };
        ReflectionTestUtils.setField(tool, "deepseekApiKey", "ds-test-key");
        ReflectionTestUtils.setField(tool, "bochaApiKey", "bocha-test-key");
        ReflectionTestUtils.setField(tool, "provider", "bocha");

        String raw = tool.execute(Map.of("query", "测试"));
        JsonNode root = objectMapper.readTree(raw);

        assertEquals(List.of("bocha"), called);
        assertEquals(1, root.path("total").asInt());
        assertEquals("Bocha命中", root.path("results").get(0).path("name").asText());
    }

    @Test
    void execute_throwsWhenNoProviderKeyConfigured() {
        WebSearchTool tool = new WebSearchTool(objectMapper);
        ReflectionTestUtils.setField(tool, "deepseekApiKey", "");
        ReflectionTestUtils.setField(tool, "bochaApiKey", "");
        ReflectionTestUtils.setField(tool, "provider", "deepseek");

        BusinessException ex = assertThrows(BusinessException.class, () -> tool.execute(Map.of("query", "test")));
        assertTrue(ex.getMessage().contains("DEEPSEEK_API_KEY"));
    }
}
