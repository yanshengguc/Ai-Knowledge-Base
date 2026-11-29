package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.controller.ChatController;
import com.yansheng.aiknowledgebase.controller.RetrievalController;
import com.yansheng.aiknowledgebase.dto.ChatDTO;
import com.yansheng.aiknowledgebase.dto.RetrievalLocateDTO;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.ChatService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.impl.RetrievalServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ChatAndRetrievalAuthGuardTest {

    private RetrievalService retrievalService;
    private RetrievalController retrievalController;

    private VectorSearchService vectorSearchService;
    private RerankService rerankService;
    @SuppressWarnings("unchecked")
    private RedisTemplate<String, Object> redisTemplate;
    private ChunkMapper chunkMapper;
    private FileMapper fileMapper;
    private OutlineMapper outlineMapper;
    private RetrievalServiceImpl retrievalServiceImpl;

    private ChatService chatService;
    private RateLimitService rateLimitService;
    private ChatQuotaService chatQuotaService;
    private ChatRunRegistry runs;
    private ChatController chatController;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        UserContext.remove();

        retrievalService = mock(RetrievalService.class);
        retrievalController = new RetrievalController(retrievalService);

        vectorSearchService = mock(VectorSearchService.class);
        rerankService = mock(RerankService.class);
        redisTemplate = mock(RedisTemplate.class);
        chunkMapper = mock(ChunkMapper.class);
        fileMapper = mock(FileMapper.class);
        outlineMapper = mock(OutlineMapper.class);
        retrievalServiceImpl = new RetrievalServiceImpl(
                vectorSearchService, rerankService, redisTemplate, chunkMapper, fileMapper, outlineMapper);
        ReflectionTestUtils.setField(retrievalServiceImpl, "topK", 3);
        ReflectionTestUtils.setField(retrievalServiceImpl, "similarityThreshold", 0.35);
        ReflectionTestUtils.setField(retrievalServiceImpl, "rerankEnabled", false);
        ReflectionTestUtils.setField(retrievalServiceImpl, "hybridEnabled", true);
        ReflectionTestUtils.setField(retrievalServiceImpl, "treeBoostEnabled", false);

        chatService = mock(ChatService.class);
        rateLimitService = mock(RateLimitService.class);
        chatQuotaService = mock(ChatQuotaService.class);
        runs = mock(ChatRunRegistry.class);
        chatController = new ChatController(
                chatService, rateLimitService, chatQuotaService, new ObjectMapper(), runs);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static RetrievalLocateDTO validLocateDto() {
        RetrievalLocateDTO dto = new RetrievalLocateDTO();
        dto.setQuery("secret query");
        return dto;
    }

    private static ChatDTO validChatDto() {
        ChatDTO dto = new ChatDTO();
        dto.setMessage("hello");
        return dto;
    }

    @Test
    void locateRejectsUnauthenticatedCallerBeforeRetrieval() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> retrievalController.locate(validLocateDto()));
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(retrievalService);
    }

    @Test
    void retrieveTopKRejectsUnauthenticatedCallerWithoutGlobalVectorSearch() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> retrievalServiceImpl.retrieveTopK("secret query"));
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(vectorSearchService, rerankService, redisTemplate, chunkMapper, fileMapper, outlineMapper);
    }

    @Test
    void reserveRunRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.reserveRun());
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(rateLimitService, runs);
    }

    @Test
    void cancelRunRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.cancelRun("run-1"));
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(runs);
    }

    @Test
    void chatRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.chat(validChatDto()));
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(rateLimitService, chatQuotaService, chatService);
    }

    @Test
    void streamRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.stream(validChatDto()));
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(rateLimitService, chatQuotaService, chatService, runs);
    }

    @Test
    void historyRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.history());
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(chatService);
    }

    @Test
    void clearRejectsUnauthenticatedCaller() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> chatController.clear());
        assertEquals("用户未登录", ex.getMessage());
        verifyNoInteractions(runs, chatService);
    }

    @Test
    void authenticatedChatAndStreamRejectNullDtoWithBusinessException() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);

        BusinessException chatEx = assertThrows(BusinessException.class,
                () -> chatController.chat(null));
        assertEquals("消息不能为空", chatEx.getMessage());

        BusinessException streamEx = assertThrows(BusinessException.class,
                () -> chatController.stream(null));
        assertEquals("消息不能为空", streamEx.getMessage());

        verifyNoInteractions(rateLimitService, chatQuotaService, chatService, runs);
    }
}
