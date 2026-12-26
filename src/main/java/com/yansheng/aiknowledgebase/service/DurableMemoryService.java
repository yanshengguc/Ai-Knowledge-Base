package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.MemoryEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.vo.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.*;

/** Committed DB source first, then a single bounded provider attempt; no background jobs. */
@Service
@Slf4j
public class DurableMemoryService {
    private final MemoryPersistence persistence;
    private final DurableMemoryVectorStore vectors;
    private final EmbeddingService embeddings;
    private final boolean enabled;
    private final boolean governance;
    private final float threshold;
    private final int capacity;
    private final int days;
    private final int maxLength;
    private final int leaseSeconds;

    public DurableMemoryService(
            MemoryPersistence persistence,
            DurableMemoryVectorStore vectors,
            EmbeddingService embeddings,
            @Value("${memory.persistence.enabled:false}") boolean enabled,
            @Value("${memory.governance.enabled:true}") boolean governance,
            @Value("${memory.governance.dedup-threshold:0.92}") float threshold,
            @Value("${memory.governance.max-per-user:500}") int capacity,
            @Value("${memory.governance.retention-days:180}") int days,
            @Value("${memory.governance.content-max-length:200}") int maxLength,
            @Value("${memory.persistence.claim-seconds:300}") int leaseSeconds) {
        this.persistence = persistence;
        this.vectors = vectors;
        this.embeddings = embeddings;
        this.enabled = enabled;
        this.governance = governance;
        this.threshold = threshold;
        this.capacity = capacity;
        this.days = days;
        this.maxLength = maxLength;
        this.leaseSeconds = leaseSeconds;
    }

    public void requireUser(Long userId) {
        persistence.requireUser(userId);
    }

    public boolean available() {
        return enabled && maxLength > 0 && leaseSeconds > 0 && leaseSeconds <= 300 && persistence.available();
    }

    private void requireAvailable(Long userId) {
        requireUser(userId);
        if (!available()) throw new BusinessException("记忆持久化暂不可用");
    }

    public Map<String, Object> status(Long userId) {
        requireUser(userId);
        boolean isAvailable = available();
        String reason = null;
        if (!isAvailable) {
            if (!enabled) {
                reason = "disabled";
            } else if (maxLength <= 0 || leaseSeconds <= 0 || leaseSeconds > 300) {
                reason = "config_invalid";
            } else {
                reason = "table_missing";
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", enabled);
        result.put("available", isAvailable);
        result.put("reason", reason);
        result.put("maxLength", maxLength);
        result.put("maxPerUser", capacity);
        result.put("governanceEnabled", governance);
        return result;
    }

    public MemoryPersistence.Acceptance accept(Long userId, String content) {
        requireAvailable(userId);
        MemoryPersistence.Acceptance accepted = persistence.accept(userId, content, maxLength, governance, capacity, days);
        if (accepted.created()) {
            try {
                process(accepted.id(), userId, false, false, false);
            } catch (Exception failure) {
                log.warn("记忆正文已提交，索引待显式补偿，id={}", accepted.id());
            }
        }
        return accepted;
    }

    private enum Outcome { READY, DELETED, PENDING, BUSY }

    private Outcome process(String id, Long userId, boolean explicit, boolean initialize, boolean orphan) {
        MemoryEntity claim = persistence.claim(id, userId, leaseSeconds, explicit, orphan);
        if (claim == null) return Outcome.BUSY;
        try {
            if (!vectors.ensureAvailable(initialize)) {
                persistence.fail(claim, "向量暂不可用，待显式补偿");
                return Outcome.PENDING;
            }
            if (claim.getLiveMarker() == null) {
                if (!vectors.delete(id)) {
                    persistence.fail(claim, "远端删除未确认，待补偿");
                    return Outcome.PENDING;
                }
                return persistence.finishDelete(claim) ? Outcome.DELETED : Outcome.PENDING;
            }
            float[] vector = embeddings.embed(claim.getContent());
            if (governance) {
                List<DurableMemoryVectorStore.Hit> hits = vectors.query(userId, vector, Math.min(100, capacity > 0 ? capacity : 20));
                List<String> ids = hits.stream()
                        .filter(hit -> !id.equals(hit.id()) && hit.distance() <= 1f - threshold)
                        .map(DurableMemoryVectorStore.Hit::id).distinct().toList();
                if (!persistence.visible(userId, ids).isEmpty()) {
                    if (!persistence.semanticDuplicate(claim, ids)) persistence.fail(claim, "语义去重完成条件已变化");
                    return Outcome.PENDING;
                }
            }
            if (!vectors.upsert(claim, vector)) {
                persistence.fail(claim, "远端索引未确认，待补偿");
                return Outcome.PENDING;
            }
            return persistence.finishIndex(claim) ? Outcome.READY : Outcome.PENDING;
        } catch (Exception failure) {
            log.warn("持久记忆补偿未完成，id={}, type={}", id, failure.getClass().getSimpleName());
            try {
                persistence.fail(claim, claim.getLiveMarker() == null
                        ? "删除结果未知，待显式补偿" : "索引结果未知，待显式补偿");
            } catch (Exception unavailable) {
                log.warn("持久记忆失败状态暂不可写，保留租约恢复定位，id={}", id);
            }
            return Outcome.PENDING;
        }
    }

    public List<String> recall(Long userId, String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0) return List.of();
        try {
            requireAvailable(userId);
            if (!vectors.ensureAvailable(false)) return List.of();
            List<DurableMemoryVectorStore.Hit> hits = vectors.query(userId, embeddings.embed(query), topK);
            List<String> ids = hits.stream().map(DurableMemoryVectorStore.Hit::id).distinct().toList();
            Map<String, MemoryEntity> found = new HashMap<>();
            for (MemoryEntity row : persistence.visible(userId, ids)) found.put(row.getId(), row);
            List<String> result = new ArrayList<>();
            for (String id : ids) {
                if (found.containsKey(id)) result.add(found.get(id).getContent());
            }
            return result;
        } catch (Exception unavailable) {
            return List.of();
        }
    }

    private static MemoryRecordVO view(MemoryEntity row) {
        return new MemoryRecordVO(row.getId(), row.getLiveMarker() == null ? null : row.getContent(),
                row.getSyncState(), row.getDeletedReason(), row.getCreatedAt(), row.getExpiresAt(),
                row.getDeletedAt(), row.getLastError());
    }

    public MemoryPageVO list(Long userId, int page, int size, boolean deleted) {
        return list(userId, page, size, deleted, null);
    }

    public MemoryPageVO list(Long userId, int page, int size, boolean deleted, String query) {
        requireUser(userId);
        int p = Math.max(1, page);
        int s = size <= 0 ? 10 : Math.min(100, size);
        if (!available()) {
            return new MemoryPageVO(false, p, s, 0L, List.of());
        }
        String escaped = escapeLikeQuery(query);
        if (escaped == null) {
            return new MemoryPageVO(true, p, s, persistence.count(userId, deleted),
                    persistence.list(userId, deleted, s, (long) (p - 1) * s).stream()
                            .map(DurableMemoryService::view).toList());
        }
        return new MemoryPageVO(true, p, s, persistence.countSearch(userId, deleted, escaped),
                persistence.search(userId, deleted, escaped, s, (long) (p - 1) * s).stream()
                        .map(DurableMemoryService::view).toList());
    }

    private String escapeLikeQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (maxLength > 0 && trimmed.length() > maxLength) {
            int end = maxLength;
            if (Character.isHighSurrogate(trimmed.charAt(end - 1))) {
                end--;
            }
            trimmed = trimmed.substring(0, end);
            if (trimmed.isEmpty()) {
                return null;
            }
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '\\' || c == '%' || c == '_') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    public MemoryRecordVO create(Long userId, String content) {
        requireAvailable(userId);
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException("记忆内容不能为空");
        }
        if (trimmed.length() > maxLength) {
            throw new BusinessException("记忆内容不能超过 " + maxLength + " 字");
        }
        MemoryPersistence.Acceptance accepted = accept(userId, trimmed);
        return view(persistence.current(accepted.id()));
    }

    public MemoryRecordVO edit(Long userId, String id, String content) {
        requireAvailable(userId);
        if (!isValidMemoryId(id)) {
            throw new BusinessException("记忆不存在或无权访问");
        }
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException("记忆内容不能为空");
        }
        if (trimmed.length() > maxLength) {
            throw new BusinessException("记忆内容不能超过 " + maxLength + " 字");
        }
        boolean changed = persistence.edit(userId, id, trimmed);
        if (changed) {
            try {
                process(id, userId, false, false, false);
            } catch (Exception failure) {
                log.warn("记忆正文已更新，索引待显式补偿，id={}", id);
            }
        }
        return view(persistence.current(id));
    }

    private static boolean isValidMemoryId(String id) {
        if (id == null || id.isBlank() || id.length() > 36) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < 0x20 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    public MemoryRecordVO delete(Long userId, String id) {
        requireAvailable(userId);
        if (!isValidMemoryId(id)) {
            throw new BusinessException("记忆不存在或无权访问");
        }
        persistence.delete(userId, id);
        process(id, userId, true, false, false);
        return view(persistence.current(id));
    }

    private static int limit(int limit) {
        return limit <= 0 ? 10 : Math.min(20, limit);
    }

    public MemoryRetryVO retry(Long userId, int limit) {
        requireAvailable(userId);
        return batch(userId, userId, false, limit(limit));
    }

    public MemoryRetryVO retryDeletions(Long adminId, int limit) {
        requireAvailable(adminId);
        return batch(adminId, null, true, limit(limit));
    }

    private MemoryRetryVO batch(Long actor, Long owner, boolean tombstones, int limit) {
        List<MemoryEntity> selected = persistence.candidates(owner, tombstones, limit);
        int ready = 0, deleted = 0, pending = 0, busy = 0;
        boolean initialize = true;
        Set<String> seen = new HashSet<>();
        for (MemoryEntity row : selected) {
            if (!seen.add(row.getId())) continue;
            requireUser(actor);
            Outcome result = process(row.getId(), row.getUserId(), true, initialize, tombstones);
            if (result != Outcome.BUSY) initialize = false;
            switch (result) {
                case READY -> ready++;
                case DELETED -> deleted++;
                case PENDING -> pending++;
                case BUSY -> busy++;
            }
        }
        return new MemoryRetryVO(ready + deleted + pending, ready, deleted, pending, busy);
    }
}
