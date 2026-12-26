package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
import java.util.Set;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class VectorSearchServiceImpl implements VectorSearchService {

    private static final Logger log = LoggerFactory.getLogger(VectorSearchServiceImpl.class);

    /** query embedding 缓存 TTL:同一问题的向量化结果可复用(embedding 与用户无关) */
    private static final long EMBED_CACHE_TTL_MINUTES = 60;

    private final EmbeddingService embeddingService;
    private final VectorStoreService vectorStoreService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final FileMapper fileMapper;
    private ChunkMapper chunkMapper;
    @Autowired public void setChunkMapper(ChunkMapper mapper) { this.chunkMapper = mapper; }

    public VectorSearchServiceImpl(EmbeddingService embeddingService,
                                   VectorStoreService vectorStoreService,
                                   RedisTemplate<String, Object> redisTemplate,
                                   FileMapper fileMapper) {
        this.embeddingService = embeddingService;
        this.vectorStoreService = vectorStoreService;
        this.redisTemplate = redisTemplate;
        this.fileMapper = fileMapper;
    }

    @Override
    public List<SearchResult> search(String query, int topK) {
        // 查询向量带缓存:相同问题不重复调 embedding API
        float[] queryVector = embedWithCache(query);
        return vectorStoreService.search(queryVector, topK);
    }

    @Override
    public List<SearchResult> searchForUser(String query, int topK, Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId不能为空");
        }
        // 用户拥有的文件范围 → filter 表达式,向量检索只在该范围内召回(多用户隔离)
        List<Long> fileIds = fileMapper.selectFileIdsByUserId(userId);
        return searchWithinFileIds(query, topK, userId, fileIds, null);
    }

    @Override
    public List<SearchResult> searchForUser(String query, int topK, Long userId, List<Long> scopedFileIds) {
        if (userId == null) {
            throw new IllegalArgumentException("userId不能为空");
        }
        if (scopedFileIds == null) {
            return searchForUser(query, topK, userId);
        }
        List<Long> effectiveIds = scopedFileIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (effectiveIds.isEmpty()) {
            return List.of();
        }
        return searchWithinFileIds(query, topK, userId, effectiveIds, Set.copyOf(effectiveIds));
    }

    private List<SearchResult> searchWithinFileIds(String query, int topK, Long userId,
                                                   List<Long> fileIds, Set<Long> scopedFileSet) {
        if (fileIds == null || fileIds.isEmpty()) {
            return new ArrayList<>();
        }
        String filter = fileIds.stream()
                .map(id -> "file_id = " + id)
                .collect(Collectors.joining(" OR "));

        float[] queryVector = embedWithCache(query);
        List<SearchResult> candidates = vectorStoreService.search(queryVector, topK, filter);
        if (chunkMapper == null) throw new IllegalStateException("认证向量候选无法确认当前来源");
        if (candidates == null) throw new IllegalStateException("向量候选结果未确认");
        List<Long> ids = candidates.stream().filter(Objects::nonNull).map(SearchResult::getChunkId)
                .filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return new ArrayList<>();
        List<SearchResult> current = chunkMapper.selectSearchResultsByIds(userId, ids);
        if (current == null) throw new IllegalStateException("认证向量候选来源未确认");
        Map<Long, SearchResult> byId = new HashMap<>();
        for (SearchResult row : current) if (row != null) byId.put(row.getChunkId(), row);
        List<SearchResult> verified = new ArrayList<>();
        for (SearchResult candidate : candidates) {
            if (candidate == null || candidate.getChunkId() == null || candidate.getFileId() == null) continue;
            SearchResult row = byId.get(candidate.getChunkId());
            if (row == null || row.getContent() == null || !candidate.getFileId().equals(row.getFileId())) continue;
            // 纵深防御:即使向量库 filter 忽略或回传越界条目,回表后再次严格校验属于本次限定文件集合
            if (scopedFileSet != null && !scopedFileSet.contains(row.getFileId())) continue;
            SearchResult safe = new SearchResult(row.getFileId(), row.getChunkId(), row.getContent(), candidate.getScore());
            safe.setChunkIndex(row.getChunkIndex());
            verified.add(safe);
        }
        return verified;
    }

    private float[] embedWithCache(String query) {
        String key = "embed:q:" + md5(query.trim().toLowerCase());

        Object cached = null;
        try {
            cached = redisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("query向量缓存读取失败, key={}, error={}", key, e.getMessage());
        }
        if (cached instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Number) {
            return toFloatArray(list);
        }

        float[] vector = embeddingService.embed(query);

        // 写缓存统一存 List<Float>(float[] 经 JSON 序列化往返不可靠,统一转列表)
        try {
            List<Float> floats = new ArrayList<>(vector.length);
            for (float v : vector) {
                floats.add(v);
            }
            redisTemplate.opsForValue().set(key, floats, EMBED_CACHE_TTL_MINUTES, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("query向量缓存写入失败, key={}, error={}", key, e.getMessage());
        }
        return vector;
    }

    private float[] toFloatArray(List<?> numbers) {
        float[] vector = new float[numbers.size()];
        for (int i = 0; i < numbers.size(); i++) {
            vector[i] = ((Number) numbers.get(i)).floatValue();
        }
        return vector;
    }

    private String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
