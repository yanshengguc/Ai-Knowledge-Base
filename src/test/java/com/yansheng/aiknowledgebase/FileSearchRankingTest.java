package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.impl.FileSearchServiceImpl;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FileSearchRankingTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void clearUserContext() {
        UserContext.remove();
    }

    @Test
    void keepsNearestChunkWhenFarChunkAppearsFirstAndPreservesFileOrder() throws Exception {
        JsonNode results = execute(List.of(
                result(10L, 0.8, "far chunk"),
                result(20L, 0.4, "other file"),
                result(10L, 0.2, "near chunk")));

        assertEquals(2, results.size());
        assertResult(results.get(0), 10L, 0.2, "near chunk");
        assertResult(results.get(1), 20L, 0.4, "other file");
    }

    @Test
    void keepsNearestChunkWhenFarChunkAppearsAfterNearChunk() throws Exception {
        JsonNode results = execute(List.of(
                result(10L, 0.2, "near chunk"),
                result(10L, 0.8, "far chunk")));

        assertEquals(1, results.size());
        assertResult(results.get(0), 10L, 0.2, "near chunk");
    }

    @Test
    void keepsFirstChunkWhenScoresAreEqual() throws Exception {
        JsonNode results = execute(List.of(
                result(10L, 0.2, "first chunk"),
                result(10L, 0.2, "second chunk")));

        assertEquals(1, results.size());
        assertResult(results.get(0), 10L, 0.2, "first chunk");
    }

    private JsonNode execute(List<SearchResult> searchResults) throws Exception {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("u7");
        UserContext.set(user);

        VectorSearchService vectorSearchService = mock(VectorSearchService.class);
        when(vectorSearchService.searchForUser("query", 5, 7L)).thenReturn(searchResults);

        FileSearchServiceImpl service = new FileSearchServiceImpl(vectorSearchService, objectMapper);
        String json = service.execute(Map.of("query", "query"));
        return objectMapper.readTree(json).get("results");
    }

    private SearchResult result(Long fileId, double score, String content) {
        return new SearchResult(fileId, null, content, score);
    }

    private void assertResult(JsonNode actual, long fileId, double score, String snippet) {
        assertEquals(fileId, actual.get("fileId").asLong());
        assertEquals(score, actual.get("score").asDouble());
        assertEquals(snippet, actual.get("snippet").asText());
    }
}
