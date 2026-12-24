/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.testFramework.TestApplicationManager;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests how quick fixes wait for an answer of the server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Quick fixes")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class PendingAnswersTest {

    /**
     * A bound that no test reaches.
     */
    @NotNull
    private static final Duration LONG = Duration.ofMinutes(5);

    @Test
    @DisplayName("wait until the answer is there, and also when it is an error")
    void waitForTheAnswer() throws InterruptedException, ExecutionException, TimeoutException {
        for (final boolean fails : new boolean[]{false, true}) {
            final CountDownLatch waiting = new CountDownLatch(1);
            final PendingAnswers answers = new PendingAnswers(LONG, () -> false, waiting::countDown);
            final CompletableFuture<Void> answer = answers.ask();
            final CompletableFuture<Boolean> fixes =
                    CompletableFuture.supplyAsync(new XiniOverridesServer.Fixes(answers)::getQuickFixesSupport);

            assertTrue(waiting.await(20, TimeUnit.SECONDS));
            assertFalse(fixes.isDone());
            if (fails) {
                answer.completeExceptionally(new IllegalStateException("broken"));
            } else {
                answer.complete(null);
            }
            assertTrue(fixes.get(20, TimeUnit.SECONDS));
        }
    }

    @Test
    @DisplayName("wait for a silent server only until the time of the question is over, however often they ask")
    void stopWaiting() {
        final AtomicInteger looks = new AtomicInteger();
        final PendingAnswers answers = new PendingAnswers(Duration.ofMillis(300), () -> false, looks::incrementAndGet);
        answers.ask();

        answers.await();
        final int first = looks.get();
        answers.await();
        assertTrue(first > 0);
        assertEquals(first, looks.get(), "a question whose time is over holds nobody up again");
    }

    @Test
    @DisplayName("never wait on the thread that draws the IDE")
    void neverHoldTheIde() {
        final PendingAnswers answers = new PendingAnswers(LONG, () -> true, () -> {
            throw new AssertionError("waited");
        });
        answers.ask();

        answers.await();
    }

    @Test
    @DisplayName("ask at once on the real thread that draws the IDE, and wait on another one")
    void knowTheThreadOfTheIde() throws InterruptedException, ExecutionException, TimeoutException {
        TestApplicationManager.getInstance();
        final PendingAnswers answers = new PendingAnswers(Duration.ofSeconds(20));
        final XiniOverridesServer.Fixes fixes = new XiniOverridesServer.Fixes(answers);
        final CompletableFuture<Void> answer = answers.ask();

        final CompletableFuture<Long> drawing = new CompletableFuture<>();
        ApplicationManager.getApplication().invokeLater(() -> {
            final long start = System.nanoTime();
            fixes.getQuickFixesSupport();
            fixes.getIntentionActionsSupport();
            drawing.complete(System.nanoTime() - start);
        }, ModalityState.any());
        assertTrue(drawing.get(50, TimeUnit.SECONDS) < TimeUnit.SECONDS.toNanos(10));

        final CompletableFuture<Boolean> background = CompletableFuture.supplyAsync(fixes::getQuickFixesSupport);
        assertThrows(TimeoutException.class, () -> background.get(200, TimeUnit.MILLISECONDS));
        answer.complete(null);
        assertTrue(background.get(20, TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("stop waiting when their thread is cancelled")
    void stopWhenCancelled() {
        final PendingAnswers answers = new PendingAnswers(LONG, () -> false, () -> {
            throw new CancellationException("cancelled");
        });
        answers.ask();

        assertThrows(CancellationException.class, new XiniOverridesServer.Fixes(answers)::getQuickFixesSupport);
    }

    @Test
    @DisplayName("wait, but the intentions at the caret do not, because the platform holds a lock around them")
    void intentionsNeverWait() {
        final PendingAnswers answers = new PendingAnswers(LONG, () -> false, () -> {
            throw new AssertionError("waited");
        });
        answers.ask();

        assertTrue(new XiniOverridesServer.Fixes(answers).getIntentionActionsSupport());
    }
}
