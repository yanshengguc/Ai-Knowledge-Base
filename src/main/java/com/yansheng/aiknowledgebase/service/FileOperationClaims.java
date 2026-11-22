package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.springframework.beans.factory.annotation.Value;
import com.yansheng.aiknowledgebase.utils.UserContext;

/** Short database-only claims. Only explicitly marked saved-chunk retries support manual lease recovery. */
@Slf4j
@Service
public class FileOperationClaims {
    public record Claim(List<FileEntity> originals, boolean withStage) {}
    private final FileMapper mapper;
    private final TransactionTemplate transaction;
    @Value("${indexing.retry-recovery.enabled:false}")
    private boolean recoveryEnabled;
    @Value("${indexing.retry-recovery.lease-seconds:900}")
    private int recoveryLeaseSeconds = 900;
    public record RetryClaim(Long id, Long knowledgeId, Long userId, String token) {}
    public FileOperationClaims(FileMapper mapper, PlatformTransactionManager transactions) {
        this.mapper=mapper;this.transaction=transactions==null?null:new TransactionTemplate(transactions);
    }
    private boolean stageAvailable() {
        try { return mapper.hasFailureStageColumn()==1; }
        catch(Exception e) { log.warn("文件重试能力暂不可用",e); return false; }
    }
    public boolean populateStages(List<FileEntity> rows) {
        if(!stageAvailable())return false;
        if(!rows.isEmpty()) {
            Map<Long,String> stages=new HashMap<>();
            for(FileEntity row:mapper.selectFailureStages(rows.stream().map(FileEntity::getId).toList())) stages.put(row.getId(),row.getFailureStage());
            rows.forEach(row->row.setFailureStage(stages.get(row.getId())));
        }
        if (recoveryEnabled) {
            rows.forEach(row -> { row.setOperationKind(null); row.setClaimToken(null); row.setClaimUntil(null); row.setRetryRecoveryExpired(null); });
            if (!recoveryAvailable()) return false;
            if (!rows.isEmpty()) try {
                Map<Long, FileEntity> metadata = new HashMap<>();
                for (FileEntity row : mapper.selectRetryRecoveryMetadata(rows.stream().map(FileEntity::getId).toList(), UserContext.getUserId())) metadata.put(row.getId(), row);
                for (FileEntity row : rows) {
                    FileEntity meta = metadata.get(row.getId());
                    if (meta != null) {
                        row.setOperationKind(meta.getOperationKind());
                        row.setClaimToken(meta.getClaimToken());
                        row.setClaimUntil(meta.getClaimUntil());
                        row.setRetryRecoveryExpired(meta.getRetryRecoveryExpired());
                    }
                }
            } catch (Exception unavailable) {
                log.warn("索引恢复资格暂不可查询");
                return false;
            }
        }
        return true;
    }
    public void updateStatus(Long id,String status,String reason,String stage) {
        int changed=stageAvailable()?mapper.updateStatusWithStage(id,status,reason,stage):mapper.updateStatus(id,status,reason);
        requireOne(changed);
    }
    private void requireTransaction() { if(transaction==null)throw new BusinessException("文件操作暂不可用，请稍后重试"); }
    private static class FileStateChanged extends BusinessException {
        FileStateChanged(String message) { super(message); }
    }
    private static void requireOne(int count) { if(count!=1)throw new FileStateChanged("文件状态已变化，请重新查询状态"); }
    private FileEntity locked(Long id,Long knowledgeId) {
        FileEntity row=mapper.selectForUpdate(id);
        if(row==null)throw new FileStateChanged("文件不存在");
        if(!Objects.equals(row.getKnowledgeId(),knowledgeId))throw new BusinessException("权限不足");
        return row;
    }
    public Claim claimKnowledgeCleanup(List<Long> enumeratedIds, Long knowledgeId) {
        try {
            return claimCleanup(enumeratedIds, knowledgeId);
        } catch (FileStateChanged changed) {
            throw new BusinessException("库内文件状态已变化，请重试删除知识库");
        }
    }

    public Claim claimCleanup(List<Long> ids,Long knowledgeId) {
        if(ids.isEmpty())return new Claim(List.of(),false);
        requireTransaction();
        boolean recovery = hasRecoveryColumns();
        boolean stage = recovery || stageAvailable();
        return transaction.execute(tx->{
            List<FileEntity> originals=new ArrayList<>();
            for(Long id:ids.stream().distinct().sorted().toList()) {
                FileEntity row=locked(id,knowledgeId);
                if(!"SUCCESS".equals(row.getStatus())&&!"FAILED".equals(row.getStatus()))throw new FileStateChanged("文件处理中或状态已变化，请重新查询状态");
                // The row lock makes this the current authoritative snapshot, including a newer failed retry.
                if (!recovery && hasRecoveryIdentity(row)) throw cleanupChanged();
                requireOne(mapper.claimCleanup(id,knowledgeId,row.getStatus(),stage,recovery)); originals.add(row);
            }
            return new Claim(List.copyOf(originals),stage);
        });
    }
    public FileEntity claimRetry(Long id,Long knowledgeId) {
        requireTransaction();
        if(!stageAvailable())throw new BusinessException("索引重试暂不可用");
        return transaction.execute(tx->{
            FileEntity row=locked(id,knowledgeId);
            if("SUCCESS".equals(row.getStatus()))return null;
            if("PROCESSING".equals(row.getStatus()))throw new BusinessException("文件处理中，请等待完成后重新查询状态");
            if(!"FAILED".equals(row.getStatus())||!"INDEX".equals(row.getFailureStage()))throw new BusinessException("该文件不支持单独重试索引，请重新上传或删除失败记录");
            requireOne(claimTerminal(id,knowledgeId,"FAILED"));return row;
        });
    }
    public void finishRetry(Long id,Long knowledgeId,String status,String reason) {
        requireOne(mapper.finishClaim(id,knowledgeId,"INDEX",true,status,reason,"FAILED".equals(status)?"INDEX":null));
    }
    public void restore(Claim claim) {
        if(claim.originals().isEmpty())return;
        requireTransaction();
        transaction.executeWithoutResult(tx->{
            for(FileEntity original:claim.originals()) {
                FileEntity current = mapper.selectForUpdate(original.getId());
                if (ownsCleanup(original, current, claim.withStage()))
                    requireOne(mapper.finishClaim(original.getId(),original.getKnowledgeId(),"CLEANUP",claim.withStage(),
                            original.getStatus(),original.getErrorMsg(),original.getFailureStage()));
            }
        });
    }

    private static boolean hasRecoveryIdentity(FileEntity row) {
        return row.getOperationKind() != null || row.getClaimToken() != null || row.getClaimUntil() != null;
    }

    private static boolean ownsCleanup(FileEntity original, FileEntity current, boolean withStage) {
        return current != null && Objects.equals(original.getId(), current.getId())
                && Objects.equals(original.getUserId(), current.getUserId())
                && Objects.equals(original.getKnowledgeId(), current.getKnowledgeId())
                && "PROCESSING".equals(current.getStatus()) && !hasRecoveryIdentity(current)
                && (!withStage || "CLEANUP".equals(current.getFailureStage()));
    }

    private static BusinessException cleanupChanged() {
        return new BusinessException("库内文件已变化，本地资料已保留，请重试");
    }

    /** Hold the parent FK gate and current child rows until all local deletes commit together. */
    public void finishKnowledgeCleanup(Long knowledgeId, Long userId, Claim claim, Runnable deleteLocalRows) {
        requireTransaction();
        transaction.executeWithoutResult(tx -> {
            if (mapper.lockCleanupParent(knowledgeId, userId) == null) throw new BusinessException("知识不存在或权限不足");
            List<FileEntity> current = mapper.lockCleanupFiles(knowledgeId);
            if (current.size() != claim.originals().size()) throw cleanupChanged();
            for (int i = 0; i < current.size(); i++) {
                FileEntity row = current.get(i);
                if (!userId.equals(row.getUserId()) || !ownsCleanup(claim.originals().get(i), row, claim.withStage())) {
                    throw cleanupChanged();
                }
            }
            deleteLocalRows.run();
        });
    }

    private boolean hasRecoveryColumns() {
        try { return mapper.hasRetryRecoveryColumns(); }
        catch (Exception unavailable) { return false; }
    }

    private int claimTerminal(Long id, Long knowledgeId, String expectedStatus) {
        // Only terminal-row claims clear obsolete identity. Never reset an existing PROCESSING task.
        return hasRecoveryColumns() ? mapper.claimTerminalClearingRecovery(id, knowledgeId, expectedStatus)
                : mapper.claimTerminal(id, knowledgeId, expectedStatus);
    }

    public boolean isRecoveryEnabled() {
        return recoveryEnabled;
    }

    public boolean recoveryAvailable() {
        if (!recoveryEnabled || recoveryLeaseSeconds < 60 || recoveryLeaseSeconds > 3600 || !stageAvailable()) return false;
        try { return mapper.hasRetryRecoveryColumns(); }
        catch (Exception unavailable) { return false; }
    }

    private static boolean completeRecovery(FileEntity row) {
        return "RETRY_INDEX".equals(row.getOperationKind()) && row.getClaimUntil() != null
                && row.getClaimToken() != null
                && row.getClaimToken().matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    }

    public boolean retryAllowed(FileEntity row, boolean available) {
        if (!available || !"INDEX".equals(row.getFailureStage())) return false;
        if (!recoveryEnabled) return "FAILED".equals(row.getStatus());
        if (row.getRetryRecoveryExpired() == null) return false; // No current DB owner/user confirmation.
        return "FAILED".equals(row.getStatus()) || ("PROCESSING".equals(row.getStatus())
                && completeRecovery(row) && Boolean.TRUE.equals(row.getRetryRecoveryExpired()));
    }

    public RetryClaim claimRecovery(Long id, Long knowledgeId, Long userId) {
        requireTransaction();
        if (!recoveryAvailable()) throw new BusinessException("索引处理中断恢复暂不可用，请确认迁移和配置");
        return transaction.execute(tx -> {
            if (userId == null || mapper.lockRetryOwner(userId, knowledgeId) == null) throw new BusinessException("权限不足或用户已失效");
            FileEntity row = locked(id, knowledgeId);
            if (!Objects.equals(row.getUserId(), userId)) throw new BusinessException("权限不足");
            if ("SUCCESS".equals(row.getStatus())) return null;
            if (!"INDEX".equals(row.getFailureStage()) || !("FAILED".equals(row.getStatus())
                    || ("PROCESSING".equals(row.getStatus()) && completeRecovery(row)))) {
                throw new BusinessException("该任务没有可恢复的索引标识，请等待或单独调查");
            }
            if ("FAILED".equals(row.getStatus()) && !mapper.hasSavedChunks(id)) {
                throw new BusinessException("没有已保存切片，无法重试索引");
            }
            String token = UUID.randomUUID().toString();
            requireOne(mapper.claimRetryRecovery(id, knowledgeId, userId, row.getClaimToken(), token, recoveryLeaseSeconds));
            return new RetryClaim(id, knowledgeId, userId, token);
        });
    }

    private boolean matches(FileEntity row, RetryClaim claim) {
        return row != null && Objects.equals(row.getUserId(), claim.userId())
                && Objects.equals(row.getKnowledgeId(), claim.knowledgeId())
                && "PROCESSING".equals(row.getStatus()) && "INDEX".equals(row.getFailureStage())
                && completeRecovery(row) && claim.token().equals(row.getClaimToken());
    }

    public void checkActive(RetryClaim claim) {
        if (!recoveryAvailable()) throw new CancellationException("索引任务恢复能力已失效");
        requireTransaction();
        try {
            transaction.executeWithoutResult(tx -> {
                if (mapper.lockRetryOwner(claim.userId(), claim.knowledgeId()) == null
                        || !matches(mapper.selectForUpdate(claim.id()), claim)
                        || mapper.renewRetryRecovery(claim.id(), claim.knowledgeId(), claim.userId(), claim.token(), recoveryLeaseSeconds) != 1) {
                    throw new CancellationException("索引任务占用或租约已失效");
                }
            });
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException unavailable) {
            // A DB check is not a provider failure and must never start embedding fallback.
            throw new CancellationException("索引任务活性暂不可确认");
        }
    }

    public boolean finishRecovery(RetryClaim claim, String status, String reason) {
        if (!recoveryAvailable()) return false;
        requireTransaction();
        return transaction.execute(tx -> {
            if (mapper.lockRetryOwner(claim.userId(), claim.knowledgeId()) == null
                    || !matches(mapper.selectForUpdate(claim.id()), claim)) return false;
            return mapper.finishRetryRecovery(claim.id(), claim.knowledgeId(), claim.userId(), claim.token(), status, reason) == 1;
        });
    }
}
