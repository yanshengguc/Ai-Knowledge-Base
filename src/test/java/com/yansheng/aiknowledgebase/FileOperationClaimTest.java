package com.yansheng.aiknowledgebase;
import com.yansheng.aiknowledgebase.entity.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.service.FileOperationClaims;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import java.util.*;
import java.time.LocalDateTime;
import java.util.concurrent.locks.ReentrantLock;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class FileOperationClaimTest {
    @Test void laterBusyTargetRollsBackEarlierClaimBeforeAnyExternalWork() {
        Store s=new Store(); s.row(1L,"FAILED","INDEX","old reason"); s.row(2L,"PROCESSING","INDEX","busy");
        assertThrows(BusinessException.class,()->s.ops.claimCleanup(List.of(2L,1L),10L));
        assertEquals("FAILED",s.rows.get(1L).getStatus()); assertEquals("old reason",s.rows.get(1L).getErrorMsg());
    }
    @Test void restoresFreshLockedSnapshotAfterAnOlderReaderSawDifferentFailure() {
        Store s=new Store(); s.row(1L,"FAILED","INDEX","old reason"); FileEntity stale=copy(s.rows.get(1L));
        s.rows.get(1L).setErrorMsg("new failure after retry");
        var claim=assertDoesNotThrow(()->s.ops.claimCleanup(List.of(stale.getId()),10L));
        assertEquals("PROCESSING",s.rows.get(1L).getStatus());
        assertDoesNotThrow(()->s.ops.restore(claim)); assertEquals("new failure after retry",s.rows.get(1L).getErrorMsg());
        assertEquals("FAILED",s.rows.get(1L).getStatus()); assertEquals("INDEX",s.rows.get(1L).getFailureStage());
    }
    @Test void retryAndDeleteClaimsExcludeOneAnotherAndTerminalUpdateChecksOwnership() {
        Store s=new Store(); s.row(1L,"FAILED","INDEX","retry");
        assertDoesNotThrow(()->s.ops.claimRetry(1L,10L)); assertEquals("PROCESSING",s.rows.get(1L).getStatus());
        assertThrows(BusinessException.class,()->s.ops.claimCleanup(List.of(1L),10L));
        assertThrows(BusinessException.class,()->s.ops.claimRetry(1L,10L));
        assertDoesNotThrow(()->s.ops.finishRetry(1L,10L,"SUCCESS",null)); assertNull(s.rows.get(1L).getFailureStage());
        assertThrows(BusinessException.class,()->s.ops.finishRetry(1L,10L,"FAILED","late"));
        assertEquals("SUCCESS",s.rows.get(1L).getStatus());
    }
    @Test void legacySchemaKeepsOldStatusWritesButCannotClaimRetry() {
        Store s=new Store(); s.schema=false; s.row(1L,"FAILED",null,"legacy");
        assertDoesNotThrow(()->s.ops.updateStatus(1L,"FAILED","new cause","INDEX"));
        assertEquals("new cause",s.rows.get(1L).getErrorMsg()); assertFalse(s.ops.populateStages(List.of(s.rows.get(1L))));
        assertThrows(BusinessException.class,()->s.ops.claimRetry(1L,10L));
        var c=s.ops.claimCleanup(List.of(1L),10L); s.ops.restore(c); assertEquals("FAILED",s.rows.get(1L).getStatus());
        verify(s.files).claimCleanup(1L,10L,"FAILED",false,false);
    }
    @Test void zeroAffectedClaimCannotPretendThatItReservedAFile() {
        Store s=new Store(); s.row(1L,"FAILED","INDEX","retry"); s.rejectUpdates=true;
        assertThrows(BusinessException.class,()->s.ops.claimRetry(1L,10L)); assertEquals("FAILED",s.rows.get(1L).getStatus());
    }
    @Test void cleanupStageRestoresOnlyRowsStillHeldByThisOperation() {
        Store s = new Store(); s.row(1L,"FAILED","INDEX","retry reason"); s.row(2L,"SUCCESS",null,null);
        var claim = s.ops.claimCleanup(List.of(2L,1L),10L);
        assertEquals("CLEANUP", s.rows.get(1L).getFailureStage());
        FileEntity changed = s.rows.get(2L);
        changed.setFailureStage("INDEX"); changed.setOperationKind("RETRY_INDEX"); changed.setClaimToken("new token");
        s.ops.restore(claim);
        assertEquals("FAILED", s.rows.get(1L).getStatus());
        assertEquals("INDEX", s.rows.get(1L).getFailureStage());
        assertEquals("retry reason", s.rows.get(1L).getErrorMsg());
        assertEquals("PROCESSING", changed.getStatus()); assertEquals("new token", changed.getClaimToken());
    }
    @ParameterizedTest
    @ValueSource(strings={"missing","new","owner","terminal","stage","lease"})
    void changedFileSetOrClaimRejectsBeforeLocalDeletion(String drift) {
        Store s = new Store(); s.row(1L,"SUCCESS",null,null); s.row(2L,"FAILED","INDEX","keep reason");
        var claim = s.ops.claimCleanup(List.of(2L,1L),10L);
        FileEntity first = s.rows.get(1L);
        switch (drift) {
            case "missing" -> s.rows.remove(1L);
            case "new" -> s.row(3L,"PROCESSING",null,null);
            case "owner" -> first.setUserId(2L);
            case "terminal" -> first.setStatus("FAILED");
            case "stage" -> first.setFailureStage("INDEX");
            case "lease" -> first.setClaimToken("other operation");
            default -> throw new AssertionError(drift);
        }
        BusinessException conflict = assertThrows(BusinessException.class,
                () -> s.ops.finishKnowledgeCleanup(10L,1L,claim,() -> fail("unexpected local delete")));
        assertTrue(conflict.getMessage().contains("重试"));
        s.ops.restore(claim);
        assertEquals("FAILED", s.rows.get(2L).getStatus());
        assertEquals("INDEX", s.rows.get(2L).getFailureStage());
    }
    static FileEntity copy(FileEntity row) { if(row==null)return null; FileEntity c=new FileEntity();BeanUtils.copyProperties(row,c);return c; }
    /** Stateful transport double; real SQL locking/rollback evidence comes from the isolated MySQL suite. */
    static class Store {
        final FileMapper files; final Map<Long,FileEntity> rows; final FileOperationClaims ops;
        boolean schema=true,rejectUpdates; boolean recoverySchema=true,ownerAlive=true; LocalDateTime clock=LocalDateTime.of(2026,10,30,19,0); final ReentrantLock lock=new ReentrantLock(); Map<Long,FileEntity> snapshot;
        java.util.function.Supplier<Runnable> enlist = () -> () -> {};
        Runnable restoreParticipants;
        Store(){this(mock(FileMapper.class),new LinkedHashMap<>());}
        Store(FileMapper files,Map<Long,FileEntity> rows) {
            this.files=files;this.rows=rows;
            when(files.hasFailureStageColumn()).thenAnswer(c->schema?1:0);
            when(files.hasSavedChunks(anyLong())).thenReturn(true);
            when(files.hasRetryRecoveryColumns()).thenAnswer(c->schema && recoverySchema);
            when(files.lockCleanupParent(anyLong(),anyLong())).thenAnswer(c ->
                    ownerAlive && Objects.equals(c.getArgument(0), 10L) && Objects.equals(c.getArgument(1), 1L) ? 10L : null);
            when(files.lockCleanupFiles(anyLong())).thenAnswer(c -> rows.values().stream()
                    .filter(row -> Objects.equals(row.getKnowledgeId(),c.getArgument(0)))
                    .sorted(Comparator.comparing(FileEntity::getId)).map(FileOperationClaimTest::copy).toList());
            when(files.claimCleanup(anyLong(),anyLong(),anyString(),anyBoolean(),anyBoolean())).thenAnswer(c -> {
                int count = files.claimTerminal(c.getArgument(0), c.getArgument(1), c.getArgument(2));
                if (count == 1) {
                    FileEntity row = rows.get(c.getArgument(0));
                    if (c.<Boolean>getArgument(3)) row.setFailureStage("CLEANUP");
                    if (c.<Boolean>getArgument(4)) { row.setOperationKind(null); row.setClaimToken(null); row.setClaimUntil(null); }
                }
                return count;
            });
            when(files.lockRetryOwner(anyLong(),anyLong())).thenAnswer(c->ownerAlive&&Objects.equals(c.getArgument(0),1L)&&Objects.equals(c.getArgument(1),10L)?1L:null);
            when(files.selectRetryRecoveryMetadata(anyList(),anyLong())).thenAnswer(c->{List<Long> ids=c.getArgument(0);Long uid=c.getArgument(1);return rows.values().stream().filter(r->ids.contains(r.getId())&&ownerAlive&&Objects.equals(uid,r.getUserId())).map(r->{FileEntity v=copy(r);v.setRetryRecoveryExpired(r.getClaimUntil()!=null&&!r.getClaimUntil().isAfter(clock));return v;}).toList();});
            when(files.claimRetryRecovery(anyLong(),anyLong(),anyLong(),nullable(String.class),anyString(),anyInt())).thenAnswer(c->{FileEntity r=rows.get(c.getArgument(0));if(!owned(r,c.getArgument(1),c.getArgument(2)))return 0;boolean failed="FAILED".equals(r.getStatus());boolean expired="PROCESSING".equals(r.getStatus())&&"RETRY_INDEX".equals(r.getOperationKind())&&Objects.equals(r.getClaimToken(),c.getArgument(3))&&r.getClaimUntil()!=null&&!r.getClaimUntil().isAfter(clock);if(!"INDEX".equals(r.getFailureStage())||(!failed&&!expired))return 0;r.setStatus("PROCESSING");r.setErrorMsg(null);r.setOperationKind("RETRY_INDEX");r.setClaimToken(c.getArgument(4));r.setClaimUntil(clock.plusSeconds(c.<Integer>getArgument(5)));return 1;});
            when(files.renewRetryRecovery(anyLong(),anyLong(),anyLong(),anyString(),anyInt())).thenAnswer(c->{FileEntity r=rows.get(c.getArgument(0));if(!active(r,c.getArgument(1),c.getArgument(2),c.getArgument(3)))return 0;r.setClaimUntil(clock.plusSeconds(c.<Integer>getArgument(4)));return 1;});
            when(files.finishRetryRecovery(anyLong(),anyLong(),anyLong(),anyString(),anyString(),nullable(String.class))).thenAnswer(c->{FileEntity r=rows.get(c.getArgument(0));if(!active(r,c.getArgument(1),c.getArgument(2),c.getArgument(3)))return 0;r.setStatus(c.getArgument(4));r.setErrorMsg(c.getArgument(5));r.setFailureStage("FAILED".equals(r.getStatus())?"INDEX":null);r.setOperationKind(null);r.setClaimToken(null);r.setClaimUntil(null);return 1;});
            when(files.selectById(anyLong())).thenAnswer(c->copy(rows.get(c.getArgument(0))));
            when(files.selectForUpdate(anyLong())).thenAnswer(c->copy(rows.get(c.getArgument(0))));
            when(files.selectFailureStages(anyList())).thenAnswer(c->{List<Long> ids=c.getArgument(0);return ids.stream().map(rows::get).filter(Objects::nonNull).map(FileOperationClaimTest::copy).toList();});
            when(files.claimTerminal(anyLong(),anyLong(),nullable(String.class))).thenAnswer(c->{
                FileEntity row=rows.get(c.getArgument(0)); if(rejectUpdates||row==null||!Objects.equals(row.getKnowledgeId(),c.getArgument(1))||!Objects.equals(row.getStatus(),c.getArgument(2)))return 0;
                row.setStatus("PROCESSING"); return 1;
            });
            when(files.claimTerminalClearingRecovery(anyLong(),anyLong(),nullable(String.class))).thenAnswer(c->{int changed=files.claimTerminal(c.getArgument(0),c.getArgument(1),c.getArgument(2));if(changed==1){FileEntity row=rows.get(c.getArgument(0));row.setOperationKind(null);row.setClaimToken(null);row.setClaimUntil(null);}return changed;});
            when(files.finishClaim(anyLong(),anyLong(),nullable(String.class),anyBoolean(),anyString(),nullable(String.class),nullable(String.class))).thenAnswer(c->{
                FileEntity row=rows.get(c.getArgument(0));boolean stage=c.getArgument(3);
                if(rejectUpdates||row==null||!"PROCESSING".equals(row.getStatus())||!Objects.equals(row.getKnowledgeId(),c.getArgument(1))||(stage&&!Objects.equals(row.getFailureStage(),c.getArgument(2))))return 0;
                row.setStatus(c.getArgument(4));row.setErrorMsg(c.getArgument(5));if(stage)row.setFailureStage(c.getArgument(6));return 1;
            });
            doAnswer(c->{FileEntity row=rows.get(c.getArgument(0));if(row==null)return 0;row.setStatus(c.getArgument(1));row.setErrorMsg(c.getArgument(2));return 1;}).when(files).updateStatus(anyLong(),anyString(),nullable(String.class));
            when(files.updateStatusWithStage(anyLong(),anyString(),nullable(String.class),nullable(String.class))).thenAnswer(c->{FileEntity row=rows.get(c.getArgument(0));if(row==null)return 0;row.setStatus(c.getArgument(1));row.setErrorMsg(c.getArgument(2));row.setFailureStage(c.getArgument(3));return 1;});
            doAnswer(c->rows.remove(c.getArgument(0))==null?0:1).when(files).deleteById(anyLong());
            doAnswer(c->{Long kid=c.getArgument(0);int before=rows.size();rows.values().removeIf(row->Objects.equals(kid,row.getKnowledgeId()));return before-rows.size();}).when(files).deleteByKnowledgeId(anyLong());
            PlatformTransactionManager tx=new PlatformTransactionManager(){
                public TransactionStatus getTransaction(TransactionDefinition d){lock.lock();snapshot=new LinkedHashMap<>();rows.forEach((id,row)->snapshot.put(id,copy(row)));restoreParticipants=enlist.get();TransactionSynchronizationManager.setActualTransactionActive(true);return new SimpleTransactionStatus();}
                public void commit(TransactionStatus s){TransactionSynchronizationManager.setActualTransactionActive(false);lock.unlock();}
                public void rollback(TransactionStatus s){rows.clear();snapshot.forEach((id,row)->rows.put(id,copy(row)));restoreParticipants.run();TransactionSynchronizationManager.setActualTransactionActive(false);lock.unlock();}
            };
            ops=new FileOperationClaims(files,tx);
        }
        boolean owned(FileEntity r,Long kid,Long uid){return ownerAlive&&r!=null&&Objects.equals(r.getUserId(),uid)&&Objects.equals(r.getKnowledgeId(),kid)&&Objects.equals(uid,1L)&&Objects.equals(kid,10L);}
        boolean active(FileEntity r,Long kid,Long uid,String token){return owned(r,kid,uid)&&"PROCESSING".equals(r.getStatus())&&"INDEX".equals(r.getFailureStage())&&"RETRY_INDEX".equals(r.getOperationKind())&&Objects.equals(token,r.getClaimToken())&&r.getClaimUntil()!=null&&r.getClaimUntil().isAfter(clock);}
        void row(Long id,String status,String stage,String error){FileEntity row=new FileEntity();row.setId(id);row.setKnowledgeId(10L);row.setUserId(1L);row.setStatus(status);row.setFailureStage(stage);row.setErrorMsg(error);rows.put(id,row);}
    }
}
