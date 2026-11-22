package com.yansheng.aiknowledgebase.common.chat;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;

/** Single-process, one current turn per user. No persistent/resumable agent state is implied. */
@Component
public class ChatRunRegistry implements AutoCloseable {
    private record Entry(ChatRun run, long expiresAt) {}
    private final Map<Long, Entry> current = new HashMap<>();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 8, 60, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> daemon(task, "chat-run"));
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> daemon(task, "chat-run-expiry"));
    private final long lifetimeNanos;

    public ChatRunRegistry(@Value("${chat.sse-timeout-ms:300000}") long lifetimeMs) {
        if (lifetimeMs <= 0) throw new IllegalArgumentException("chat.sse-timeout-ms must be positive");
        lifetimeNanos = TimeUnit.MILLISECONDS.toNanos(lifetimeMs);
        timer.scheduleWithFixedDelay(this::expire, Math.min(lifetimeMs, 1000), Math.min(lifetimeMs, 1000), TimeUnit.MILLISECONDS);
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name); thread.setDaemon(true); return thread;
    }

    public synchronized ChatRun reserve(Long userId) {
        if (userId == null) throw new BusinessException("请先登录");
        expire();
        Entry previous = current.get(userId);
        if (previous != null) previous.run().cancel();
        if (previous == null && current.size() >= 512) throw new BusinessException("聊天服务繁忙,请稍后重试");
        ChatRun run = new ChatRun();
        current.put(userId, new Entry(run, System.nanoTime() + lifetimeNanos));
        return run;
    }

    public synchronized ChatRun start(Long userId, String runId) {
        ChatRun run = runId == null ? reserve(userId) : owned(userId, runId);
        try { run.start(); }
        catch (IllegalStateException e) { throw new BusinessException("本轮任务已停止或已启动,请重新发送"); }
        return run;
    }

    private ChatRun owned(Long userId, String runId) {
        Entry entry = current.get(userId);
        if (entry == null || !entry.run().id().equals(runId)) throw new BusinessException("本轮任务不存在或已过期");
        if (System.nanoTime() - entry.expiresAt() >= 0) {
            entry.run().cancel(); current.remove(userId);
            throw new BusinessException("本轮任务不存在或已过期");
        }
        return entry.run();
    }

    public synchronized String cancel(Long userId, String runId) {
        Entry entry = current.get(userId);
        // Same response for unknown/expired/other users' identifiers: no information or side effects leak.
        if (entry == null || !entry.run().id().equals(runId)) return "not_found";
        entry.run().cancel(); return entry.run().status();
    }

    public synchronized void clear(Long userId, Runnable clearHistory) {
        Entry entry = current.remove(userId);
        if (entry != null) entry.run().cancel();
        clearHistory.run();
    }

    public void execute(ChatRun run, Runnable work) {
        FutureTask<Void> task = new FutureTask<>(work, null);
        run.onCancel(() -> { task.cancel(true); workers.remove(task); });
        try { workers.execute(task); }
        catch (RejectedExecutionException busy) { run.cancel(); throw new BusinessException("聊天服务繁忙,请稍后重试"); }
    }

    public void monitor(ChatRun run, Runnable heartbeat) {
        ScheduledFuture<?> pulse = timer.scheduleWithFixedDelay(() -> {
            try { run.commit(heartbeat); } catch (CancellationException ignored) { }
        }, 10, 10, TimeUnit.SECONDS);
        run.onSettled(() -> pulse.cancel(false));
    }

    private synchronized void expire() {
        long now = System.nanoTime();
        current.entrySet().removeIf(entry -> {
            if (now - entry.getValue().expiresAt() < 0) return false;
            entry.getValue().run().cancel(); return true;
        });
    }

    @Override @PreDestroy public synchronized void close() {
        current.values().forEach(entry -> entry.run().cancel()); current.clear();
        workers.shutdownNow(); timer.shutdownNow();
    }
}
