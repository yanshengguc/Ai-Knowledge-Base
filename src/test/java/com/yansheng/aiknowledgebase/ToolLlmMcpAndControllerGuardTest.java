package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.tool.Tool;
import com.yansheng.aiknowledgebase.common.tool.ToolCallbackAdapter;
import com.yansheng.aiknowledgebase.common.tool.ToolRegistry;
import com.yansheng.aiknowledgebase.controller.AdminController;
import com.yansheng.aiknowledgebase.controller.KnowledgeController;
import com.yansheng.aiknowledgebase.controller.RetrievalController;
import com.yansheng.aiknowledgebase.dto.KnowledgeAddDTO;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.entity.ChatResponse;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mcp.KnowledgeMcpTools;
import com.yansheng.aiknowledgebase.service.AdminService;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.FileService;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.KnowledgeService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.PromptService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.ChatServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.FileTraceServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.FunctionCallingServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.GenerationServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.GraphServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.WebSearchTool;
import com.yansheng.aiknowledgebase.utils.HttpRetryUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.GraphVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ToolLlmMcpAndControllerGuardTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static void loginAs(Long id, String username) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername(username);
        UserContext.set(user);
    }

    @Test
    void fileTrace_nullParamsThrowsBusinessException() {
        FileService fileService = mock(FileService.class);
        FileTraceServiceImpl service = new FileTraceServiceImpl(fileService, objectMapper);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.execute(null));
        assertTrue(ex.getMessage().contains("fileId"));
        verifyNoInteractions(fileService);
    }

    @Test
    void webSearch_nullParamsThrowsBusinessException() {
        WebSearchTool tool = new WebSearchTool(objectMapper);
        ReflectionTestUtils.setField(tool, "bochaApiKey", "test-key");

        BusinessException ex = assertThrows(BusinessException.class, () -> tool.execute(null));
        assertTrue(ex.getMessage().contains("query"));
    }

    @Test
    void webSearch_nonPositiveCountFallsBackToDefaultWithoutSendingZeroOrNegative() throws Exception {
        java.util.List<Integer> capturedCounts = new java.util.ArrayList<>();
        WebSearchTool tool = new WebSearchTool(objectMapper) {
            @Override
            protected String callBocha(String query, int count) {
                capturedCounts.add(count);
                return "{\"data\":{\"webPages\":{\"value\":[]}}}";
            }
        };
        ReflectionTestUtils.setField(tool, "bochaApiKey", "test-key");

        tool.execute(Map.of("query", "java", "count", 0));
        tool.execute(Map.of("query", "java", "count", -3));
        tool.execute(Map.of("query", "java", "count", 3));
        tool.execute(Map.of("query", "java", "count", 99));

        assertEquals(List.of(5, 5, 3, 10), capturedCounts);
    }

    @Test
    @SuppressWarnings("unchecked")
    void toolCallbackAdapter_nullBlankAndLiteralNullPassEmptyMapInsteadOfCrashing() {
        Tool tool = mock(Tool.class);
        when(tool.getToolName()).thenReturn("mock_tool");
        when(tool.getToolDescription()).thenReturn("desc");
        when(tool.execute(any())).thenReturn("ok");

        ToolCallbackAdapter adapter = new ToolCallbackAdapter(tool, objectMapper, "{}");

        assertEquals("ok", adapter.call(null));
        assertEquals("ok", adapter.call(""));
        assertEquals("ok", adapter.call("   "));
        assertEquals("ok", adapter.call("null"));

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(tool, times(4)).execute(captor.capture());
        for (Map<String, Object> captured : captor.getAllValues()) {
            assertNotNull(captured);
            assertTrue(captured.isEmpty());
        }
    }

    @Test
    void functionCalling_nullResponseAndNullResultReturnFallbackWithoutNpeOrFalseMaxSteps() {
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        when(toolRegistry.getAllTools()).thenReturn(List.of());
        TokenUsageService tokenUsageService = mock(TokenUsageService.class);

        FunctionCallingServiceImpl service = new FunctionCallingServiceImpl(
                chatModel, toolRegistry, objectMapper, tokenUsageService, 5);

        when(chatModel.call(any(Prompt.class))).thenReturn(null);
        String nullRespAnswer = service.execute(1L, "hi", event -> { });
        assertEquals("模型未返回有效回答，请稍后重试。", nullRespAnswer);
        assertFalse(nullRespAnswer.contains("最大执行步数"));
        verifyNoInteractions(tokenUsageService);

        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new org.springframework.ai.chat.model.ChatResponse(List.of()));
        String emptyResultAnswer = service.execute(1L, "hi", event -> { });
        assertEquals("模型未返回有效回答，请稍后重试。", emptyResultAnswer);
        assertFalse(emptyResultAnswer.contains("最大执行步数"));
    }

    @Test
    void functionCalling_nullAssistantTextDoesNotMisreportMaxSteps() {
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        when(toolRegistry.getAllTools()).thenReturn(List.of());
        TokenUsageService tokenUsageService = mock(TokenUsageService.class);

        AssistantMessage nullTextMsg = mock(AssistantMessage.class);
        when(nullTextMsg.hasToolCalls()).thenReturn(false);
        when(nullTextMsg.getText()).thenReturn(null);

        org.springframework.ai.chat.model.ChatResponse response =
                new org.springframework.ai.chat.model.ChatResponse(
                        List.of(new org.springframework.ai.chat.model.Generation(nullTextMsg)));
        when(chatModel.call(any(Prompt.class))).thenReturn(response);

        FunctionCallingServiceImpl service = new FunctionCallingServiceImpl(
                chatModel, toolRegistry, objectMapper, tokenUsageService, 5);

        String answer = service.execute(1L, "hi", event -> { });
        assertEquals("", answer);
        assertFalse(answer.contains("最大执行步数"));
    }

    @Test
    void generationService_nullResponseOrNullOutputReturnsEmptyStringWithoutNpe() {
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        GenerationServiceImpl service = new GenerationServiceImpl(chatModel, new HttpRetryUtil());

        when(chatModel.call(any(Prompt.class))).thenReturn(null);
        assertEquals("", service.generate("hello", null));

        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new org.springframework.ai.chat.model.ChatResponse(List.of()));
        assertEquals("", service.generate("hello", null));
    }

    @Test
    void chatServiceAsk_nullGeneratedAnswerNormalizedToEmptyWithoutNpe() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        PromptService promptService = mock(PromptService.class);
        GenerationService generationService = mock(GenerationService.class);
        ConversationHistoryService historyService = mock(ConversationHistoryService.class);
        WebSearchTool webSearchTool = mock(WebSearchTool.class);
        LongTermMemoryService memoryService = mock(LongTermMemoryService.class);
        TokenUsageService tokenUsageService = mock(TokenUsageService.class);
        FunctionCallingService functionCallingService = mock(FunctionCallingService.class);

        when(retrievalService.retrieveTopK("hello")).thenReturn(List.of());
        when(historyService.getHistory(1L)).thenReturn(List.of());
        when(promptService.buildChatPrompt(eq("hello"), any(), any())).thenReturn("prompt");
        when(generationService.generate(eq("prompt"), any())).thenReturn(null);

        ChatServiceImpl service = new ChatServiceImpl(
                retrievalService, promptService, generationService, historyService,
                webSearchTool, memoryService, tokenUsageService, functionCallingService);

        ChatResponse response = service.ask(1L, "hello");
        assertNotNull(response);
        assertEquals("", response.getAnswer());
        verify(historyService).append(1L, "user", "hello");
        verify(historyService).append(1L, "assistant", "");
        verify(memoryService).remember(eq(1L), eq("用户问过：hello\n回答要点："));
    }

    @Test
    void mcpTools_invalidUserIdAndNullMapperOrVectorResultsHandledSafely() throws Exception {
        VectorSearchService vectorSearchService = mock(VectorSearchService.class);
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        KnowledgeMcpTools tools = new KnowledgeMcpTools(
                vectorSearchService, knowledgeMapper, fileMapper, chunkMapper, objectMapper);

        loginAs(0L, "invalid");
        assertThrows(BusinessException.class, () -> tools.knowledge_search("test"));
        assertThrows(BusinessException.class, () -> tools.knowledge_stats());

        loginAs(1L, "valid");
        when(vectorSearchService.searchForUser(eq("test"), anyInt(), eq(1L)))
                .thenReturn(null)
                .thenReturn(Arrays.asList((SearchResult) null));

        JsonNode nullListJson = objectMapper.readTree(tools.knowledge_search("test"));
        assertTrue(nullListJson.path("results").isArray());
        assertEquals(0, nullListJson.path("results").size());

        JsonNode nullElemJson = objectMapper.readTree(tools.knowledge_search("test"));
        assertTrue(nullElemJson.path("results").isArray());
        assertEquals(0, nullElemJson.path("results").size());

        when(knowledgeMapper.selectStatsByUserId(1L)).thenReturn(null);
        when(fileMapper.selectStatusSummaryByUserId(1L)).thenReturn(null);
        JsonNode statsJson = objectMapper.readTree(tools.knowledge_stats());
        assertEquals(0, statsJson.path("knowledgeCount").asInt());
        assertEquals(0, statsJson.path("fileCount").asInt());
        assertEquals(0, statsJson.path("chunkCount").asInt());
        assertTrue(statsJson.path("statusSummary").isObject());
        assertEquals(0, statsJson.path("statusSummary").size());
    }

    @Test
    void mcpTools_nullElementInStatsRowsSkippedSafely() throws Exception {
        VectorSearchService vectorSearchService = mock(VectorSearchService.class);
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        KnowledgeMcpTools tools = new KnowledgeMcpTools(
                vectorSearchService, knowledgeMapper, fileMapper, chunkMapper, objectMapper);

        loginAs(1L, "valid");
        when(knowledgeMapper.selectStatsByUserId(1L)).thenReturn(Map.of("knowledgeCount", 2));
        when(fileMapper.selectStatusSummaryByUserId(1L))
                .thenReturn(Arrays.asList(null, Map.of("status", "SUCCESS", "count", 3)));

        JsonNode statsJson = objectMapper.readTree(tools.knowledge_stats());
        assertEquals(2, statsJson.path("knowledgeCount").asInt());
        assertEquals(3, statsJson.path("statusSummary").path("SUCCESS").asInt());
    }

    @Test
    void graphService_invalidUserIdAndNullMapperListsHandledSafely() {
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        EmbeddingService embeddingService = mock(EmbeddingService.class);
        GraphServiceImpl graphService = new GraphServiceImpl(
                knowledgeMapper, fileMapper, chunkMapper, embeddingService);

        loginAs(0L, "invalid");
        BusinessException ex = assertThrows(BusinessException.class, graphService::getGraph);
        assertEquals("未登录", ex.getMessage());

        loginAs(1L, "valid");
        when(knowledgeMapper.selectByUserId(1L)).thenReturn(null);
        GraphVO emptyGraph = graphService.getGraph();
        assertNotNull(emptyGraph);
        assertTrue(emptyGraph.getNodes().isEmpty());
        assertTrue(emptyGraph.getEdges().isEmpty());

        KnowledgeEntity k = new KnowledgeEntity();
        k.setId(10L);
        k.setTitle("k1");
        k.setCategory("cat");
        when(knowledgeMapper.selectByUserId(1L)).thenReturn(List.of(k));
        when(fileMapper.selectFileByKnowledgeId(10L)).thenReturn(null);

        GraphVO graphWithNullFiles = graphService.getGraph();
        assertEquals(1, graphWithNullFiles.getNodes().size());
        assertTrue(graphWithNullFiles.getEdges().isEmpty());
    }

    @Test
    void controllers_nullDtoRejectedCleanlyWithoutNpe() {
        AdminService adminService = mock(AdminService.class);
        AdminController adminController = new AdminController(adminService);
        adminController.updateUserRole(2L, null);
        verify(adminService).updateUserRole(2L, null);
        adminController.resetUserPassword(2L, null);
        verify(adminService).resetUserPassword(2L, null);

        RetrievalService retrievalService = mock(RetrievalService.class);
        RetrievalController retrievalController = new RetrievalController(retrievalService);
        loginAs(1L, "locator");
        assertThrows(BusinessException.class, () -> retrievalController.locate(null));
        verifyNoInteractions(retrievalService);

        KnowledgeService knowledgeService = mock(KnowledgeService.class);
        KnowledgeController knowledgeController = new KnowledgeController(knowledgeService);
        assertThrows(BusinessException.class, () -> knowledgeController.createNote(1L, null));
        verifyNoInteractions(knowledgeService);
    }

    @Test
    void retrievalController_blankQueryDtoRejectedCleanlyWithoutNpe() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        RetrievalController retrievalController = new RetrievalController(retrievalService);
        loginAs(1L, "locator");
        com.yansheng.aiknowledgebase.dto.RetrievalLocateDTO dto = new com.yansheng.aiknowledgebase.dto.RetrievalLocateDTO();
        dto.setQuery("   ");
        assertThrows(BusinessException.class, () -> retrievalController.locate(dto));
        verifyNoInteractions(retrievalService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void knowledgeService_oversizedContentExceedingMysqlTextBytesRejectedOnAddAndUpdate() {
        KnowledgeMapper knowledgeMapper = mock(KnowledgeMapper.class);
        FileMapper fileMapper = mock(FileMapper.class);
        ChunkMapper chunkMapper = mock(ChunkMapper.class);
        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        KnowledgeServiceImpl service = new KnowledgeServiceImpl(
                knowledgeMapper, fileMapper, chunkMapper,
                mock(VectorStoreService.class), mock(DocumentService.class), redisTemplate);

        loginAs(1L, "author1");
        String oversizedUtf8 = "中".repeat(22000); // 66,000 UTF-8 bytes > 65,535

        KnowledgeAddDTO addDto = new KnowledgeAddDTO();
        addDto.setTitle("Title");
        addDto.setContent(oversizedUtf8);
        assertThrows(BusinessException.class, () -> service.addKnowledge(addDto));
        verify(knowledgeMapper, never()).insert(any());

        KnowledgeUpdateDTO updateDto = new KnowledgeUpdateDTO();
        updateDto.setTitle("Title");
        updateDto.setContent(oversizedUtf8);
        assertThrows(BusinessException.class, () -> service.updateKnowledge(99L, updateDto));
        verify(knowledgeMapper, never()).update(any());

        String exactLimitAscii = "a".repeat(65535);
        KnowledgeAddDTO okAddDto = new KnowledgeAddDTO();
        okAddDto.setTitle("Title");
        okAddDto.setContent(exactLimitAscii);
        service.addKnowledge(okAddDto);
        verify(knowledgeMapper, times(1)).insert(any());

        KnowledgeEntity existing = new KnowledgeEntity();
        existing.setId(99L);
        existing.setUserId(1L);
        existing.setAuthor("author1");
        when(knowledgeMapper.selectById(99L)).thenReturn(existing);
        when(knowledgeMapper.update(any())).thenReturn(1);

        KnowledgeUpdateDTO okUpdateDto = new KnowledgeUpdateDTO();
        okUpdateDto.setTitle("Title");
        okUpdateDto.setContent(exactLimitAscii);
        service.updateKnowledge(99L, okUpdateDto);
        verify(knowledgeMapper, times(1)).update(any());
    }
}
