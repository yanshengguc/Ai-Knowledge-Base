package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.dto.LoginDTO;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.UserMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.service.impl.FileSearchServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeServiceImpl;
import com.yansheng.aiknowledgebase.service.impl.KnowledgeStatsTool;
import com.yansheng.aiknowledgebase.service.impl.UserServiceImpl;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.KnowledgePageVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ToolAuthLockoutAndReadGuardTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private VectorSearchService vectorSearchService;
    private FileSearchServiceImpl fileSearchService;

    private KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;
    private ChunkMapper chunkMapper;
    private KnowledgeStatsTool knowledgeStatsTool;
    private KnowledgeServiceImpl knowledgeService;

    private UserMapper userMapper;
    private JwtUtil jwtUtil;
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOperations;
    private UserServiceImpl userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        UserContext.remove();

        vectorSearchService = mock(VectorSearchService.class);
        fileSearchService = new FileSearchServiceImpl(vectorSearchService, objectMapper);

        knowledgeMapper = mock(KnowledgeMapper.class);
        fileMapper = mock(FileMapper.class);
        chunkMapper = mock(ChunkMapper.class);
        knowledgeStatsTool = new KnowledgeStatsTool(knowledgeMapper, fileMapper, chunkMapper, objectMapper);

        knowledgeService = new KnowledgeServiceImpl(
                knowledgeMapper,
                fileMapper,
                chunkMapper,
                mock(VectorStoreService.class),
                mock(DocumentService.class),
                mock(RedisTemplate.class));

        userMapper = mock(UserMapper.class);
        jwtUtil = mock(JwtUtil.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        userService = new UserServiceImpl(userMapper, jwtUtil, redisTemplate);
    }

    @AfterEach
    void tearDown() {
        UserContext.remove();
    }

    private static UserEntity user(Long id, String username) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setUsername(username);
        return u;
    }

    private static LoginDTO loginDto(String username, String password) {
        LoginDTO dto = new LoginDTO();
        dto.setUsername(username);
        dto.setPassword(password);
        return dto;
    }

    private Map<String, Long> wireStatefulRedisCounters() {
        Map<String, Long> store = new HashMap<>();
        when(valueOperations.get(anyString())).thenAnswer(inv -> store.get(inv.<String>getArgument(0)));
        when(valueOperations.increment(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            long next = store.getOrDefault(key, 0L) + 1L;
            store.put(key, next);
            return next;
        });
        when(redisTemplate.delete(anyString())).thenAnswer(inv -> store.remove(inv.<String>getArgument(0)) != null);
        return store;
    }

    @Test
    void fileSearch_nullParamsThrowsBusinessException() {
        UserContext.set(user(7L, "alice"));

        BusinessException ex = assertThrows(BusinessException.class, () -> fileSearchService.execute(null));

        assertEquals("缺少参数query", ex.getMessage());
        verifyNoInteractions(vectorSearchService);
    }

    @Test
    void fileSearch_missingOrInvalidUserIdFailsClosedWithoutGlobalSearch() {
        UserContext.remove();
        BusinessException missingEx = assertThrows(BusinessException.class,
                () -> fileSearchService.execute(Map.of("query", "JVM")));
        assertEquals("用户未登录", missingEx.getMessage());

        UserContext.set(user(0L, "invalid"));
        BusinessException zeroEx = assertThrows(BusinessException.class,
                () -> fileSearchService.execute(Map.of("query", "JVM")));
        assertEquals("用户未登录", zeroEx.getMessage());

        verifyNoInteractions(vectorSearchService);
    }

    @Test
    void fileSearch_nullSearchResultsHandledAsEmptyList() {
        UserContext.set(user(7L, "alice"));
        when(vectorSearchService.searchForUser("JVM", 5, 7L)).thenReturn(null);

        String json = fileSearchService.execute(Map.of("query", "JVM"));

        assertEquals("{\"results\":[]}", json);
    }

    @Test
    void knowledgeStats_missingOrInvalidUserIdFailsClosedWithoutMapperCalls() {
        UserContext.remove();
        BusinessException missingEx = assertThrows(BusinessException.class,
                () -> knowledgeStatsTool.execute(Map.of()));
        assertEquals("用户未登录", missingEx.getMessage());

        UserContext.set(user(0L, "invalid"));
        BusinessException zeroEx = assertThrows(BusinessException.class,
                () -> knowledgeStatsTool.execute(Map.of()));
        assertEquals("用户未登录", zeroEx.getMessage());

        verifyNoInteractions(knowledgeMapper, fileMapper);
    }

    @Test
    void knowledgeStats_nullCountsAndNullStatusRowsHandledSafely() throws Exception {
        UserContext.set(user(7L, "alice"));
        when(knowledgeMapper.selectStatsByUserId(7L)).thenReturn(null);
        when(fileMapper.selectStatusSummaryByUserId(7L)).thenReturn(null);

        String json = knowledgeStatsTool.execute(Map.of());
        JsonNode root = objectMapper.readTree(json);

        assertEquals(0, root.get("knowledgeCount").asInt());
        assertEquals(0, root.get("fileCount").asInt());
        assertEquals(0, root.get("chunkCount").asInt());
        assertNotNull(root.get("statusSummary"));
        assertTrue(root.get("statusSummary").isObject());
        assertEquals(0, root.get("statusSummary").size());
    }

    @Test
    void knowledgeStats_nullRowInsideStatusSummarySkippedSafely() throws Exception {
        UserContext.set(user(7L, "alice"));
        when(knowledgeMapper.selectStatsByUserId(7L)).thenReturn(Map.of(
                "knowledgeCount", 2,
                "fileCount", 3,
                "chunkCount", 10));
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(null);
        rows.add(Map.of("status", "SUCCESS", "count", 3));
        when(fileMapper.selectStatusSummaryByUserId(7L)).thenReturn(rows);

        String json = knowledgeStatsTool.execute(Map.of());
        JsonNode root = objectMapper.readTree(json);

        assertEquals(2, root.get("knowledgeCount").asInt());
        assertEquals(3, root.get("fileCount").asInt());
        assertEquals(10, root.get("chunkCount").asInt());
        assertEquals(1, root.get("statusSummary").size());
        assertEquals(3, root.get("statusSummary").get("SUCCESS").asInt());
    }

    @Test
    void login_lockoutCannotBeBypassedByCaseOrWhitespaceVariations() {
        Map<String, Long> store = wireStatefulRedisCounters();
        UserEntity alice = user(7L, "alice");
        alice.setPassword(new BCryptPasswordEncoder().encode("real-secret"));
        when(userMapper.getUserByName("alice")).thenReturn(alice);
        when(userMapper.getUserByName("Alice")).thenReturn(alice);
        when(userMapper.getUserByName("ALICE")).thenReturn(alice);

        for (int i = 0; i < 5; i++) {
            BusinessException fail = assertThrows(BusinessException.class,
                    () -> userService.login(loginDto("alice", "wrong-pass")));
            assertEquals("用户名或密码错误", fail.getMessage());
        }
        assertEquals(5L, store.get("login:fail:alice"));

        for (String variant : List.of("Alice", "ALICE", " alice ")) {
            BusinessException locked = assertThrows(BusinessException.class,
                    () -> userService.login(loginDto(variant, "real-secret")));
            assertEquals("尝试次数过多,请10分钟后再试", locked.getMessage());
        }

        verify(userMapper, times(5)).getUserByName(anyString());
        verify(jwtUtil, times(0)).generateToken(7L, "alice");
    }

    @Test
    void login_successWithCaseOrWhitespaceVariationClearsNormalizedFailKey() {
        Map<String, Long> store = wireStatefulRedisCounters();
        UserEntity alice = user(7L, "alice");
        alice.setPassword(new BCryptPasswordEncoder().encode("real-secret"));
        when(userMapper.getUserByName("alice")).thenReturn(alice);
        when(userMapper.getUserByName("Alice")).thenReturn(alice);
        when(jwtUtil.generateToken(7L, "alice")).thenReturn("jwt-token-123");

        for (int i = 0; i < 2; i++) {
            BusinessException fail = assertThrows(BusinessException.class,
                    () -> userService.login(loginDto("alice", "wrong-pass")));
            assertEquals("用户名或密码错误", fail.getMessage());
        }
        assertEquals(2L, store.get("login:fail:alice"));

        String token = userService.login(loginDto(" Alice ", "real-secret"));

        assertEquals("jwt-token-123", token);
        verify(userMapper).getUserByName("Alice");
        verify(redisTemplate).delete("login:fail:alice");
        assertNull(store.get("login:fail:alice"));
    }

    @Test
    void login_mixedCaseFailedAttemptsShareNormalizedLockoutCounter() {
        Map<String, Long> store = wireStatefulRedisCounters();
        UserEntity alice = user(7L, "alice");
        alice.setPassword(new BCryptPasswordEncoder().encode("real-secret"));
        when(userMapper.getUserByName("alice")).thenReturn(alice);
        when(userMapper.getUserByName("ALICE")).thenReturn(alice);

        for (int i = 0; i < 3; i++) {
            assertThrows(BusinessException.class, () -> userService.login(loginDto("alice", "wrong")));
        }
        for (int i = 0; i < 2; i++) {
            assertThrows(BusinessException.class, () -> userService.login(loginDto("ALICE", "wrong")));
        }
        assertEquals(5L, store.get("login:fail:alice"));

        BusinessException locked = assertThrows(BusinessException.class,
                () -> userService.login(loginDto(" aLiCe ", "real-secret")));
        assertEquals("尝试次数过多,请10分钟后再试", locked.getMessage());
        verify(userMapper, times(5)).getUserByName(anyString());
    }

    @Test
    void knowledgeReadMethods_missingOrInvalidUserIdFailClosedWithoutMapperCalls() {
        for (UserEntity invalidUser : new UserEntity[]{null, user(0L, "zero")}) {
            if (invalidUser == null) {
                UserContext.remove();
            } else {
                UserContext.set(invalidUser);
            }

            assertEquals("权限不足", assertThrows(BusinessException.class,
                    () -> knowledgeService.getKnowledgeList()).getMessage());
            assertEquals("权限不足", assertThrows(BusinessException.class,
                    () -> knowledgeService.getKnowledgePage(1, 10, null, null)).getMessage());
            assertEquals("权限不足", assertThrows(BusinessException.class,
                    () -> knowledgeService.getCategories()).getMessage());
            assertEquals("权限不足", assertThrows(BusinessException.class,
                    () -> knowledgeService.exportMarkdown()).getMessage());
        }

        verifyNoInteractions(knowledgeMapper, fileMapper);
    }

    @Test
    void knowledgeReadMethods_nullMapperResultsHandledSafely() {
        UserContext.set(user(7L, "alice"));
        when(knowledgeMapper.selectByUserId(7L)).thenReturn(null);
        when(knowledgeMapper.countPageByUserId(7L, null, null)).thenReturn(0L);
        when(knowledgeMapper.selectPageByUserId(7L, null, null, 10, 0L)).thenReturn(null);

        assertTrue(knowledgeService.getKnowledgeList().isEmpty());

        KnowledgePageVO page = knowledgeService.getKnowledgePage(1, 10, null, null);
        assertNotNull(page.getList());
        assertTrue(page.getList().isEmpty());

        String markdown = knowledgeService.exportMarkdown();
        assertTrue(markdown.contains("- 知识条目数: 0"));
    }
}
