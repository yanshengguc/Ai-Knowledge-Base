package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.config.TokenCostProperties;
import com.yansheng.aiknowledgebase.entity.TokenUsageEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.TokenUsageMapper;
import com.yansheng.aiknowledgebase.service.impl.TokenUsageServiceImpl;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TokenUsageServiceAndMapperTest {

    private static final String MAPPER_RESOURCE = "mapper/TokenUsageMapper.xml";
    private static final String MAPPER_NS = "com.yansheng.aiknowledgebase.mapper.TokenUsageMapper";
    private static final String CHAT_MODEL = "deepseek-flash";
    private static final String EMBEDDING_MODEL = "text-embedding-v3";

    private TokenCostProperties costProperties() {
        TokenCostProperties props = new TokenCostProperties();
        TokenCostProperties.ModelPrice chat = new TokenCostProperties.ModelPrice();
        chat.setInputPerM(1.5);
        chat.setOutputPerM(4.5);
        props.getModels().put(CHAT_MODEL, chat);

        TokenCostProperties.ModelPrice embed = new TokenCostProperties.ModelPrice();
        embed.setInputPerM(0.5);
        embed.setOutputPerM(0.0);
        props.getModels().put(EMBEDDING_MODEL, embed);
        return props;
    }

    private TokenUsageServiceImpl service(TokenUsageMapper mapper, TokenCostProperties props) {
        return new TokenUsageServiceImpl(mapper, props, CHAT_MODEL, EMBEDDING_MODEL);
    }

    private Configuration parseMapperConfiguration() throws Exception {
        Configuration config = new Configuration();
        try (InputStream in = TokenUsageServiceAndMapperTest.class.getClassLoader().getResourceAsStream(MAPPER_RESOURCE)) {
            assertNotNull(in, "Missing mapper resource: " + MAPPER_RESOURCE);
            new XMLMapperBuilder(in, config, MAPPER_RESOURCE, config.getSqlFragments()).parse();
        }
        return config;
    }

    private static String normalizeSql(String sql) {
        return sql.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    // ===== Mapper XML contract tests =====

    @Test
    void selectEmbeddingSummaryProjectsTodayAndMonthCosts() throws Exception {
        Configuration config = parseMapperConfiguration();
        MappedStatement ms = config.getMappedStatement(MAPPER_NS + ".selectEmbeddingSummary");
        assertNotNull(ms);

        BoundSql boundSql = ms.getBoundSql(null);
        String sql = normalizeSql(boundSql.getSql());

        assertTrue(sql.contains("as totaltokens"), "Expected totalTokens alias in SQL: " + sql);
        assertTrue(sql.contains("as totalcost"), "Expected totalCost alias in SQL: " + sql);
        assertTrue(sql.contains("as todaytokens"), "Expected todayTokens alias in SQL: " + sql);
        assertTrue(sql.contains("as todaycost"), "Expected todayCost alias in SQL: " + sql);
        assertTrue(sql.contains("as monthtokens"), "Expected monthTokens alias in SQL: " + sql);
        assertTrue(sql.contains("as monthcost"), "Expected monthCost alias in SQL: " + sql);
        assertTrue(sql.contains("curdate()"), "Expected curdate() filter in SQL: " + sql);
        assertTrue(sql.contains("date_format(now(), '%y-%m-01')"), "Expected month start filter in SQL: " + sql);
        assertTrue(sql.contains("where type = 'embedding'"), "Expected embedding type filter in SQL: " + sql);
    }

    @Test
    void chatSummaryAndDailyTrendBindCleanly() throws Exception {
        Configuration config = parseMapperConfiguration();

        MappedStatement chatMs = config.getMappedStatement(MAPPER_NS + ".selectChatSummaryByUserId");
        assertNotNull(chatMs);
        BoundSql chatBound = chatMs.getBoundSql(42L);
        assertTrue(normalizeSql(chatBound.getSql()).contains("user_id = ?"));

        MappedStatement trendMs = config.getMappedStatement(MAPPER_NS + ".selectDailyTrend");
        assertNotNull(trendMs);
        BoundSql trendBound = trendMs.getBoundSql(Map.of("userId", 42L, "days", 14));
        assertTrue(normalizeSql(trendBound.getSql()).contains("user_id = ?"));
        assertEquals(2, trendBound.getParameterMappings().size());
    }

    // ===== Service unit tests =====

    @Test
    void mixedSignNegativeTokensAreClampedToZeroBeforeInsertAndCostEstimate() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenCostProperties props = costProperties();
        TokenUsageServiceImpl svc = service(mapper, props);

        svc.recordChat(7L, 1_000_000L, -500_000L);
        svc.recordChat(7L, -1_000_000L, 100_000L);

        ArgumentCaptor<TokenUsageEntity> captor = ArgumentCaptor.forClass(TokenUsageEntity.class);
        verify(mapper, times(2)).insert(captor.capture());

        List<TokenUsageEntity> saved = captor.getAllValues();

        TokenUsageEntity first = saved.get(0);
        assertEquals(7L, first.getUserId());
        assertEquals("chat", first.getType());
        assertEquals(1_000_000, first.getPromptTokens());
        assertEquals(0, first.getCompletionTokens());
        assertEquals(1_000_000, first.getTotalTokens());
        assertEquals(props.estimate(CHAT_MODEL, 1_000_000L, 0L), first.getCostCny());
        assertTrue(first.getCostCny().compareTo(BigDecimal.ZERO) >= 0);

        TokenUsageEntity second = saved.get(1);
        assertEquals(7L, second.getUserId());
        assertEquals("chat", second.getType());
        assertEquals(0, second.getPromptTokens());
        assertEquals(100_000, second.getCompletionTokens());
        assertEquals(100_000, second.getTotalTokens());
        assertEquals(props.estimate(CHAT_MODEL, 0L, 100_000L), second.getCostCny());
        assertTrue(second.getCostCny().compareTo(BigDecimal.ZERO) >= 0);
    }

    @Test
    void zeroAndBothNegativeTokensSkipInsert() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenUsageServiceImpl svc = service(mapper, costProperties());

        svc.recordChat(7L, 0L, 0L);
        svc.recordChat(7L, -10L, -5L);
        svc.recordEmbedding(0L);
        svc.recordEmbedding(-100L);

        verifyNoInteractions(mapper);
    }

    @Test
    void largeTokenSumSaturatesAtIntegerMaxWhileCostUsesFullLongPrecision() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenCostProperties props = costProperties();
        TokenUsageServiceImpl svc = service(mapper, props);

        svc.recordChat(7L, Integer.MAX_VALUE, 100L);

        ArgumentCaptor<TokenUsageEntity> captor = ArgumentCaptor.forClass(TokenUsageEntity.class);
        verify(mapper).insert(captor.capture());
        TokenUsageEntity entity = captor.getValue();

        assertEquals(Integer.MAX_VALUE, entity.getPromptTokens());
        assertEquals(100, entity.getCompletionTokens());
        assertEquals(Integer.MAX_VALUE, entity.getTotalTokens());
        assertEquals(props.estimate(CHAT_MODEL, Integer.MAX_VALUE, 100L), entity.getCostCny());
    }

    @Test
    void recordChatWithNullUserIdSkipsInsert() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenUsageServiceImpl svc = service(mapper, costProperties());

        svc.recordChat(null, 100L, 50L);

        verifyNoInteractions(mapper);
    }

    @Test
    void recordEmbeddingWritesGlobalRowWithPositiveCost() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenCostProperties props = costProperties();
        TokenUsageServiceImpl svc = service(mapper, props);

        svc.recordEmbedding(500_000L);

        ArgumentCaptor<TokenUsageEntity> captor = ArgumentCaptor.forClass(TokenUsageEntity.class);
        verify(mapper).insert(captor.capture());
        TokenUsageEntity entity = captor.getValue();

        assertNull(entity.getUserId());
        assertEquals("embedding", entity.getType());
        assertEquals(EMBEDDING_MODEL, entity.getModel());
        assertEquals(500_000, entity.getPromptTokens());
        assertEquals(0, entity.getCompletionTokens());
        assertEquals(500_000, entity.getTotalTokens());
        assertEquals(props.estimate(EMBEDDING_MODEL, 500_000L, 0L), entity.getCostCny());
        assertTrue(entity.getCostCny().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void mapperInsertExceptionsAreSwallowedByRecordMethods() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        doThrow(new RuntimeException("db down")).when(mapper).insert(any(TokenUsageEntity.class));
        TokenUsageServiceImpl svc = service(mapper, costProperties());

        assertDoesNotThrow(() -> svc.recordChat(7L, 100L, 50L));
        assertDoesNotThrow(() -> svc.recordEmbedding(500L));
        verify(mapper, times(2)).insert(any(TokenUsageEntity.class));
    }

    @Test
    void summaryWithNullUserIdThrowsBusinessExceptionWithoutTouchingMapper() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        TokenUsageServiceImpl svc = service(mapper, costProperties());

        BusinessException ex = assertThrows(BusinessException.class, () -> svc.summary(null));
        assertFalse(ex.getMessage().isBlank());
        verifyNoInteractions(mapper);
    }

    @Test
    void summaryDefaultsNullMapperResultsToEmptyCollections() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        when(mapper.selectChatSummaryByUserId(42L)).thenReturn(null);
        when(mapper.selectEmbeddingSummary()).thenReturn(null);
        when(mapper.selectDailyTrend(42L, 14)).thenReturn(null);
        TokenUsageServiceImpl svc = service(mapper, costProperties());

        Map<String, Object> result = svc.summary(42L);

        assertEquals(Map.of(), result.get("chat"));
        assertEquals(Map.of(), result.get("embedding"));
        assertEquals(List.of(), result.get("trend"));
    }

    @Test
    void summaryHappyPathReturnsChatEmbeddingAndTrend() {
        TokenUsageMapper mapper = mock(TokenUsageMapper.class);
        Map<String, Object> chat = Map.of("totalTokens", 1200L, "monthCost", new BigDecimal("0.012000"));
        Map<String, Object> embedding = Map.of(
                "totalTokens", 3400L,
                "todayCost", new BigDecimal("0.001000"),
                "monthCost", new BigDecimal("0.005000")
        );
        List<Map<String, Object>> trend = List.of(Map.of("day", "2026-11-24", "tokens", 1200L));

        when(mapper.selectChatSummaryByUserId(42L)).thenReturn(chat);
        when(mapper.selectEmbeddingSummary()).thenReturn(embedding);
        when(mapper.selectDailyTrend(42L, 14)).thenReturn(trend);

        TokenUsageServiceImpl svc = service(mapper, costProperties());
        Map<String, Object> result = svc.summary(42L);

        assertSame(chat, result.get("chat"));
        assertSame(embedding, result.get("embedding"));
        assertSame(trend, result.get("trend"));
    }
}
