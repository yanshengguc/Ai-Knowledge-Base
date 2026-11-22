package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CancellationException;
import static org.junit.jupiter.api.Assertions.*;

class ChatRunRegistryTest {
    @Test void cancellationCannotTargetAnotherUsersTurnAndUnknownIdsAreTerminal() {
        try (var registry = new ChatRunRegistry(300000)) {
            var alice = registry.reserve(1L); var bob = registry.reserve(2L);
            assertEquals("not_found", assertDoesNotThrow(() -> registry.cancel(2L, alice.id())));
            assertEquals("reserved", alice.status()); assertEquals("reserved", bob.status());
            assertThrows(BusinessException.class, () -> registry.start(2L, alice.id()));
        }
    }

    @Test void reservationOfANewTurnFencesEveryLateCommitFromThePreviousTurn() {
        try (var registry = new ChatRunRegistry(300000)) {
            List<String> history = new ArrayList<>(); var old = registry.reserve(1L);
            old.commit(() -> history.add("old question"));
            old.onCancel(() -> history.add("old stopped"));
            var next = registry.reserve(1L); next.commit(() -> history.add("new question"));
            assertThrows(CancellationException.class, () -> old.commit(() -> history.add("late answer")));
            assertEquals(List.of("old question", "old stopped", "new question"), history);
        }
    }

    @Test void stoppingDuringConnectionSetupPreventsStartAndRepeatedStopIsHarmless() {
        try (var registry = new ChatRunRegistry(300000)) {
            var run = registry.reserve(1L);
            assertEquals("stopped", registry.cancel(1L, run.id()));
            assertEquals("stopped", registry.cancel(1L, run.id()));
            assertThrows(BusinessException.class, () -> registry.start(1L, run.id()));
        }
    }

    @Test void aRunCannotExecuteTwice() {
        try (var registry = new ChatRunRegistry(300000)) {
            var run = registry.reserve(1L); registry.start(1L, run.id());
            assertThrows(BusinessException.class, () -> registry.start(1L, run.id()));
        }
    }

    @Test void clearingCancelsBeforeDeletingHistoryAndOldTaskCannotRepopulateIt() {
        try (var registry = new ChatRunRegistry(300000)) {
            List<String> history = new ArrayList<>(); var run = registry.reserve(1L);
            run.onCancel(() -> history.add("partial")); registry.clear(1L, history::clear);
            assertThrows(CancellationException.class, () -> run.commit(() -> history.add("late")));
            assertTrue(history.isEmpty());
        }
    }

    @Test void stoppingInterruptsTheWorkerInsteadOfOnlyClosingTheStream() throws Exception {
        try (var registry = new ChatRunRegistry(300000)) {
            var run = registry.reserve(1L); registry.start(1L, run.id());
            CountDownLatch started = new CountDownLatch(1), interrupted = new CountDownLatch(1);
            registry.execute(run, () -> {
                started.countDown();
                try { new CountDownLatch(1).await(); }
                catch (InterruptedException expected) { interrupted.countDown(); }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS)); registry.cancel(1L, run.id());
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
        }
    }
}
