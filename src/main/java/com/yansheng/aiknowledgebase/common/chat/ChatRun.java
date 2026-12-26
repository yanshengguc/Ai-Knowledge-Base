package com.yansheng.aiknowledgebase.common.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** One turn's cancellation scope. Short history/event commits are fenced against cancellation. */
public final class ChatRun {
    private final String id = UUID.randomUUID().toString();
    private final List<Runnable> cancellationHooks = new ArrayList<>();
    private final List<Runnable> settlementHooks = new ArrayList<>();
    private Consumer<Object> metaListener;
    private boolean started;
    private boolean cancelled;
    private boolean completed;

    public String id() { return id; }

    public synchronized void onMeta(Consumer<Object> listener) {
        if (!cancelled && !completed) {
            this.metaListener = listener;
        }
    }

    public synchronized void emitMeta(Object meta) {
        if (cancelled || completed || meta == null) {
            return;
        }
        Consumer<Object> listener = this.metaListener;
        if (listener != null) {
            listener.accept(meta);
        }
    }

    public synchronized String status() {
        return cancelled ? "stopped" : completed ? "completed" : started ? "running" : "reserved";
    }

    public synchronized void start() {
        checkActive();
        if (started) throw new IllegalStateException("任务不能重复启动");
        started = true;
    }

    public synchronized void checkActive() {
        if (cancelled || completed || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Chat run stopped");
        }
    }

    public synchronized void commit(Runnable action) {
        checkActive();
        action.run();
    }

    public synchronized void onCancel(Runnable action) {
        if (cancelled) action.run();
        else if (!completed) cancellationHooks.add(action);
    }

    public synchronized void onSettled(Runnable action) {
        if (cancelled || completed) action.run();
        else settlementHooks.add(action);
    }

    private void settle() {
        for (Runnable hook : List.copyOf(settlementHooks)) {
            try { hook.run(); } catch (Exception ignored) { }
        }
        settlementHooks.clear();
    }

    public synchronized void cancel() {
        if (cancelled || completed) return;
        cancelled = true;
        // History snapshots registered by the service precede emitter/worker cleanup where possible.
        for (Runnable hook : List.copyOf(cancellationHooks)) {
            try { hook.run(); } catch (Exception ignored) { /* remaining resources still need cleanup */ }
        }
        cancellationHooks.clear();
        settle();
    }

    public synchronized void finish(Runnable action) {
        checkActive();
        completed = true;
        cancellationHooks.clear();
        try { action.run(); } finally { settle(); }
    }
}
