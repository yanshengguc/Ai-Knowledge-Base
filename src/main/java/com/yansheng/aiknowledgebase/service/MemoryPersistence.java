package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.mapper.MemoryMapper;
import com.yansheng.aiknowledgebase.entity.MemoryEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.IntSupplier;

/** Database-only short transactions; callers perform every provider operation after these methods return. */
@Service
public class MemoryPersistence {
    public record Acceptance(String id, boolean created) {}

    private final MemoryMapper mapper;
    private final TransactionTemplate transactions;

    public MemoryPersistence(MemoryMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.transactions = new TransactionTemplate(manager);
    }

    private int probe() {
        try {
            int count = mapper.tableCount();
            if (count == 0) return 0;
            if (count != 1 || !mapper.schemaAvailable()) throw unavailable();
            return 1;
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException("记忆持久化暂不可用");
    }

    public boolean available() {
        try {
            return probe() == 1;
        } catch (Exception failure) {
            return false;
        }
    }

    private void requireSchema() {
        if (probe() != 1) throw unavailable();
    }

    public void requireUser(Long userId) {
        try {
            if (userId == null || !mapper.userExists(userId)) throw new BusinessException("用户不存在或已失效");
        } catch (BusinessException failure) {
            throw failure;
        } catch (Exception failure) {
            throw unavailable();
        }
    }

    private void lockUser(Long userId) {
        if (userId == null || mapper.lockUser(userId) == null) throw new BusinessException("用户不存在或已失效");
    }

    private boolean lockOwnerIfPresent(Long userId) {
        // A current locking read must precede consistent reads, including when waiting for another claim.
        return mapper.lockUser(userId) != null;
    }

    private static String normalize(String text, int maxLength) {
        if (maxLength <= 0 || text == null || text.isBlank()) throw new BusinessException("记忆内容为空或长度配置无效");
        if (text.length() > maxLength) {
            int end = maxLength;
            if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            text = text.substring(0, end);
        }
        if (text.isBlank()) throw new BusinessException("记忆内容为空");
        return text;
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    public Acceptance accept(Long userId, String text, int maxLength, boolean governance, int capacity, int days) {
        requireSchema();
        String body = normalize(text, maxLength);
        String hash = hash(body);
        return transactions.execute(tx -> {
            lockUser(userId);
            mapper.expire(userId);
            MemoryEntity existing = mapper.findLive(userId, hash);
            if (existing != null) return new Acceptance(existing.getId(), false);
            if (governance && capacity > 0) {
                long count = mapper.countLive(userId);
                if (count >= capacity) {
                    int remove = Math.toIntExact(count - capacity + 1);
                    for (MemoryEntity row : mapper.oldest(userId, remove)) {
                        if (mapper.tombstone(row.getId(), userId, "CAPACITY") != 1) throw unavailable();
                    }
                }
            }
            MemoryEntity row = new MemoryEntity();
            row.setId(UUID.randomUUID().toString());
            row.setUserId(userId);
            row.setContent(body);
            row.setContentHash(hash);
            if (mapper.insert(row, governance && days > 0 ? days : 0) != 1) throw unavailable();
            return new Acceptance(row.getId(), true);
        });
    }

    public MemoryEntity claim(String id, Long userId, int seconds, boolean explicit, boolean orphan) {
        requireSchema();
        if (seconds <= 0 || seconds > 300) throw new BusinessException("记忆租约配置无效");
        return transactions.execute(tx -> {
            boolean owner = orphan ? lockOwnerIfPresent(userId) : false;
            if (!orphan) {
                lockUser(userId);
                owner = true;
            }
            if (owner) mapper.expire(userId);
            MemoryEntity row = mapper.lockRecord(id);
            if (row == null || !userId.equals(row.getUserId())) return null;
            boolean deleted = row.getLiveMarker() == null;
            if (!owner && !deleted) return null;
            if (!deleted && !"PENDING".equals(row.getSyncState())) return null;
            if (deleted && !Set.of("DELETE_PENDING", "DELETED").contains(row.getSyncState())) return null;
            if (mapper.busyCount(userId) > 0) return null;
            String token = UUID.randomUUID().toString();
            if (mapper.claim(id, userId, token, seconds, explicit) != 1) return null;
            return mapper.lockRecord(id);
        });
    }

    public boolean finishIndex(MemoryEntity claim) {
        requireSchema();
        return transactions.execute(tx -> {
            boolean owner = lockOwnerIfPresent(claim.getUserId());
            MemoryEntity row = mapper.lockRecord(claim.getId());
            if (row == null) return false;
            if (!owner && row.getLiveMarker() != null) mapper.tombstone(row.getId(), row.getUserId(), "USER_DELETED");
            if (owner) mapper.expire(row.getUserId());
            if (mapper.finishIndex(row.getId(), row.getUserId(), claim.getClaimToken()) == 1) return true;
            // Retain cleanup identity after late physical writes without stealing a newer token.
            mapper.flagTombstone(row.getId(), row.getUserId());
            mapper.release(row.getId(), row.getUserId(), claim.getClaimToken(), "索引完成条件已变化，待补偿");
            return false;
        });
    }

    public boolean finishDelete(MemoryEntity claim) {
        requireSchema();
        return transactions.execute(tx -> {
            lockOwnerIfPresent(claim.getUserId());
            MemoryEntity row = mapper.lockRecord(claim.getId());
            if (row == null || row.getLiveMarker() != null) return false;
            // Orphan tombstones need no owner, but an old empty fetch cannot clear a newer cleanup marker.
            if (mapper.finishDelete(row.getId(), row.getUserId(), claim.getClaimToken(), claim.getUpdatedAt()) == 1) return true;
            mapper.release(row.getId(), row.getUserId(), claim.getClaimToken(), "删除确认租约已变化，待补偿");
            return false;
        });
    }

    public boolean semanticDuplicate(MemoryEntity claim, List<String> candidateIds) {
        requireSchema();
        return transactions.execute(tx -> {
            lockUser(claim.getUserId());
            mapper.lockRecord(claim.getId());
            // Deletes share this user lock. Decide eligibility using the database clock here.
            if (candidateIds.isEmpty() || mapper.visibleReady(claim.getUserId(), candidateIds).isEmpty()) return false;
            return mapper.semanticDuplicate(claim.getId(), claim.getUserId(), claim.getClaimToken()) == 1;
        });
    }

    public void fail(MemoryEntity claim, String reason) {
        requireSchema();
        transactions.executeWithoutResult(tx -> {
            boolean owner = lockOwnerIfPresent(claim.getUserId());
            MemoryEntity row = mapper.lockRecord(claim.getId());
            if (row == null) return;
            if (!owner && row.getLiveMarker() != null) mapper.tombstone(row.getId(), row.getUserId(), "USER_DELETED");
            mapper.flagTombstone(row.getId(), row.getUserId());
            mapper.release(row.getId(), row.getUserId(), claim.getClaimToken(), reason);
        });
    }

    public MemoryEntity delete(Long userId, String id) {
        requireSchema();
        return transactions.execute(tx -> {
            lockUser(userId);
            MemoryEntity row = mapper.lockRecord(id);
            if (row == null || !userId.equals(row.getUserId())) throw new BusinessException("记忆不存在或无权访问");
            if (row.getLiveMarker() != null && mapper.tombstone(id, userId, "USER") != 1) throw unavailable();
            return mapper.lockRecord(id);
        });
    }

    public void deleteUser(Long userId, IntSupplier deletion) {
        int state = probe();
        if (state == 0) {
            deletion.getAsInt();
            return;
        }
        transactions.executeWithoutResult(tx -> {
            lockUser(userId);
            mapper.tombstoneUser(userId);
            if (deletion.getAsInt() != 1) throw new BusinessException("删除用户失败");
        });
    }

    public List<MemoryEntity> candidates(Long userId, boolean tombstonesOnly, int limit) {
        requireSchema();
        if (userId == null) return mapper.candidates(null, true, limit);
        return transactions.execute(tx -> {
            lockUser(userId);
            mapper.expire(userId);
            return mapper.candidates(userId, tombstonesOnly, limit);
        });
    }

    public List<MemoryEntity> visible(Long userId, List<String> ids) {
        requireSchema();
        requireUser(userId);
        if (ids.isEmpty()) return List.of();
        return mapper.visibleReady(userId, ids);
    }

    public List<MemoryEntity> list(Long userId, boolean deleted, int limit, long offset) {
        requireSchema();
        requireUser(userId);
        return mapper.page(userId, deleted, limit, offset);
    }

    public long count(Long userId, boolean deleted) {
        requireSchema();
        requireUser(userId);
        return mapper.countPage(userId, deleted);
    }

    public List<MemoryEntity> search(Long userId, boolean deleted, String escapedQuery, int limit, long offset) {
        requireSchema();
        requireUser(userId);
        return mapper.pageSearch(userId, deleted, escapedQuery, limit, offset);
    }

    public long countSearch(Long userId, boolean deleted, String escapedQuery) {
        requireSchema();
        requireUser(userId);
        return mapper.countPageSearch(userId, deleted, escapedQuery);
    }

    public boolean edit(Long userId, String id, String content) {
        requireSchema();
        String newHash = hash(content);
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            lockUser(userId);
            mapper.expire(userId);
            MemoryEntity row = mapper.lockRecord(id);
            if (row == null || !userId.equals(row.getUserId()) || row.getLiveMarker() == null) {
                throw new BusinessException("记忆不存在或无权访问");
            }
            if (newHash.equals(row.getContentHash())) {
                return false;
            }
            MemoryEntity existing = mapper.findLive(userId, newHash);
            if (existing != null && !id.equals(existing.getId())) {
                throw new BusinessException("已存在相同内容的记忆");
            }
            try {
                if (mapper.updateContent(id, userId, content, newHash) != 1) {
                    throw new BusinessException("记忆不存在或无权访问");
                }
            } catch (DuplicateKeyException duplicate) {
                throw new BusinessException("已存在相同内容的记忆");
            }
            return true;
        }));
    }

    public MemoryEntity current(String id) {
        requireSchema();
        return mapper.selectAny(id);
    }
}
