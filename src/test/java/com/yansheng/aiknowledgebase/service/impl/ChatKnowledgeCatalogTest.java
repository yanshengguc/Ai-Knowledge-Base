package com.yansheng.aiknowledgebase.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.mapper.AdminMapper;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.UserMapper;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.PromptService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatKnowledgeCatalogTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    @Test
    void knowledgeStats_includesBookCatalogItems() throws Exception {
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        KnowledgeStatsTool tool = new KnowledgeStatsTool(knowledgeMapper, fileMapper, chunkMapper, objectMapper);

        UserEntity u = new UserEntity();
        u.setId(33L);
        u.setUsername("yuan");
        UserContext.set(u);

        when(knowledgeMapper.selectStatsByUserId(33L)).thenReturn(Map.of(
                "knowledgeCount", 3, "fileCount", 65, "chunkCount", 1091));
        when(fileMapper.selectStatusSummaryByUserId(33L)).thenReturn(List.of(
                Map.of("status", "SUCCESS", "count", 65)));
        when(knowledgeMapper.selectCatalogByUserId(33L, 50)).thenReturn(List.of(
                Map.of("id", 22L, "title", "实用软件工程(第3版)", "category", "课程教材", "fileCount", 11),
                Map.of("id", 23L, "title", "盐集 Distilled 架构树", "category", "项目架构", "fileCount", 15),
                Map.of("id", 24L, "title", "Java 设计模式", "category", "设计模式", "fileCount", 39)
        ));

        JsonNode root = objectMapper.readTree(tool.execute(Map.of()));
        assertEquals(3, root.get("knowledgeCount").asInt());
        assertEquals(3, root.get("items").size());
        assertEquals("实用软件工程(第3版)", root.get("items").get(0).get("title").asText());
        assertEquals(39, root.get("items").get(2).get("fileCount").asInt());
    }

    @Test
    void streamAsk_prependsUserKnowledgeCatalogEvenWhenRetrievalReturnsEmpty() {
        RetrievalService retrieval = mock(RetrievalService.class);
        PromptService prompt = new PromptServiceImpl();
        GenerationService generation = mock(GenerationService.class);
        ConversationHistoryService history = mock(ConversationHistoryService.class);
        WebSearchTool webSearch = mock(WebSearchTool.class);
        LongTermMemoryService memory = mock(LongTermMemoryService.class);
        TokenUsageService usage = mock(TokenUsageService.class);
        FunctionCallingService fc = mock(FunctionCallingService.class);
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);

        when(retrieval.retrieveTopK(anyString())).thenReturn(List.of());
        when(history.getHistory(33L)).thenReturn(List.of());
        when(memory.recall(eq(33L), anyString(), anyInt())).thenReturn(List.of());
        when(knowledgeMapper.selectStatsByUserId(33L)).thenReturn(Map.of("knowledgeCount", 3, "fileCount", 65));
        when(knowledgeMapper.selectCatalogByUserId(33L, 30)).thenReturn(List.of(
                Map.of("id", 22L, "title", "实用软件工程(第3版)", "category", "课程教材", "fileCount", 11),
                Map.of("id", 23L, "title", "盐集 Distilled 架构树", "category", "项目架构", "fileCount", 15),
                Map.of("id", 24L, "title", "Java 设计模式", "category", "设计模式", "fileCount", 39)
        ));
        when(generation.generateStream(anyString(), any())).thenReturn(Flux.just("共有3本书"));

        ChatServiceImpl chatService = new ChatServiceImpl(retrieval, prompt, generation, history, webSearch, memory, usage, fc);
        chatService.setKnowledgeMapper(knowledgeMapper);

        AtomicReference<String> answer = new AtomicReference<>("");
        chatService.streamAsk(33L, "目前有几本书", tok -> answer.set(answer.get() + tok), refs -> {});

        ArgumentCaptor<String> promptCap = ArgumentCaptor.forClass(String.class);
        verify(generation).generateStream(promptCap.capture(), any());
        String sentPrompt = promptCap.getValue();
        assertTrue(sentPrompt.contains("当前账号共有 3 个知识库条目（共 65 份文件）"));
        assertTrue(sentPrompt.contains("实用软件工程(第3版)"));
        assertTrue(sentPrompt.contains("Java 设计模式"));
        assertEquals("共有3本书", answer.get());
    }

    @Test
    void adminService_emptyWhitelistEnforcesDbRoleOnly() {
        AdminMapper adminMapper = mock(AdminMapper.class);
        UserMapper userMapper = mock(UserMapper.class);

        UserEntity yuan = new UserEntity();
        yuan.setId(33L);
        yuan.setUsername("yuan");
        yuan.setRole("user");
        UserEntity admin = new UserEntity();
        admin.setId(44L);
        admin.setUsername("aikb_admin");
        admin.setRole("admin");

        when(userMapper.getUserByName("yuan")).thenReturn(yuan);
        when(userMapper.getUserByName("aikb_admin")).thenReturn(admin);

        AdminServiceImpl service = new AdminServiceImpl("", adminMapper, userMapper);
        assertFalse(service.isAdmin("yuan"), "role=user must NOT be admin when whitelist is empty");
        assertTrue(service.isAdmin("aikb_admin"), "role=admin must be admin");
    }
}
