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
import com.intellij.openapi.progress.ProgressManager;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/**
 * Questions to the server whose answers another question has to wait for.
 *
 * <p>The time of a question counts from the moment it was asked, so several waits for the same silent server take no
 * longer than one.
 *
 * <h2>Thread safety</h2>
 * Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PendingAnswers {

    /**
     * Longest wait for one answer. The server sends it without comparing any file with the disk.
     */
    private static final Duration BOUND = Duration.ofMillis(500);

    /**
     * Time between two looks whether the waiting thread is cancelled, in milliseconds.
     */
    private static final long STEP_MILLIS = 10;

    /**
     * Longest wait for one answer in nanoseconds.
     */
    private final long bound;

    /**
     * Tells whether the current thread is the one that draws the IDE.
     */
    @NotNull
    private final BooleanSupplier drawing;

    /**
     * Ends the wait with an exception when the waiting thread is cancelled.
     */
    @NotNull
    private final Runnable cancellation;

    /**
     * The questions without an answer so far.
     */
    @NotNull
    private final Queue<Question> questions = new ConcurrentLinkedQueue<>();

    /**
     * Creates an empty list of questions with the usual bound.
     */
    PendingAnswers() {
        this(BOUND);
    }

    /**
     * Creates an empty list of questions for the threads of the IDE.
     *
     * @param bound longest wait for one answer
     */
    PendingAnswers(@NotNull final Duration bound) {
        this(bound, () -> ApplicationManager.getApplication().isDispatchThread(), ProgressManager::checkCanceled);
    }

    /**
     * Creates an empty list of questions.
     *
     * @param bound longest wait for one answer
     * @param drawing tells whether the current thread is the one that draws the IDE
     * @param cancellation ends the wait with an exception when the waiting thread is cancelled
     */
    PendingAnswers(@NotNull final Duration bound, @NotNull final BooleanSupplier drawing,
                   @NotNull final Runnable cancellation) {
        this.bound = bound.toNanos();
        this.drawing = Objects.requireNonNull(drawing, "drawing");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Notes a question that is about to be sent.
     *
     * @return to be completed in any way when the answer is there or will never come
     */
    @NotNull
    CompletableFuture<Void> ask() {
        final Question question = new Question(new CompletableFuture<>(), System.nanoTime() + this.bound);
        this.questions.removeIf(Question::isOver);
        this.questions.add(question);
        question.answer().whenComplete((nothing, failure) -> this.questions.remove(question));
        return question.answer();
    }

    /**
     * Waits until each question has its answer or its time is over. The thread that draws the IDE never waits.
     *
     * @throws com.intellij.openapi.progress.ProcessCanceledException if the caller is cancelled while it waits
     */
    void await() {
        if (this.questions.isEmpty() || this.drawing.getAsBoolean()) {
            return;
        }
        for (final Question question : this.questions) {
            while (!question.isOver()) {
                this.cancellation.run();
                question.pause();
            }
        }
        this.questions.removeIf(Question::isOver);
    }

    /**
     * One question.
     *
     * @param answer completed when the answer is there
     * @param end the {@link System#nanoTime()} at which nobody waits any more
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Question(@NotNull CompletableFuture<Void> answer, long end) {

        /**
         * Tells whether nobody has to wait for the answer any more.
         *
         * @return whether it is there or its time is over
         */
        private boolean isOver() {
            return this.answer.isDone() || System.nanoTime() - this.end >= 0;
        }

        /**
         * Waits for the answer for a moment. An interruption ends the time of the question.
         */
        private void pause() {
            try {
                this.answer.get(STEP_MILLIS, TimeUnit.MILLISECONDS);
            } catch (final TimeoutException silent) {
                // The caller looks at the time.
            } catch (final InterruptedException stopped) {
                Thread.currentThread().interrupt();
                this.answer.cancel(false);
            } catch (final ExecutionException | CancellationException failed) {
                // An answer that failed is an answer as well.
            }
        }
    }
}
