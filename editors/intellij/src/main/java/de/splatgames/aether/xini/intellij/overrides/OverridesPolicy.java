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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides after each answer whether the server is asked again, and which answer counts.
 *
 * <p>The server reads the files of a project over several requests and says so with an answer that is not complete.
 * One round begins with a change and ends with a complete answer, when the server has reached a limit of its own, or
 * when it fails too often. The same rules hold in the extension for VS Code.
 *
 * <p>Not thread-safe; the owner guards it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class OverridesPolicy {

    /**
     * Failures in a row after which the round ends; a change of any file ends a request with an error.
     */
    private static final int MAX_FAILURES = 3;

    /**
     * Incomplete answers after which the round ends.
     */
    private static final int MAX_PARTIAL = 6;

    /**
     * Answers in a row that are no fuller than the best one after which the server has reached a limit.
     */
    private static final int MAX_STALE = 2;

    /**
     * Answer that counts: the fullest one of the round, or the one shown before it.
     */
    @Nullable
    private KeyOverrides best;

    /**
     * Whether {@link #best} belongs to this round.
     */
    private boolean answered;

    /**
     * Failures since the last answer.
     */
    private int failures;

    /**
     * Incomplete answers of the round.
     */
    private int partial;

    /**
     * Answers since the best one.
     */
    private int stale;

    /**
     * Begins a round.
     *
     * @param last answer that is shown now, or {@code null} when there is none
     */
    OverridesPolicy(@Nullable final KeyOverrides last) {
        this.best = last;
    }

    /**
     * Takes one answer.
     *
     * @param answer the answer, or {@code null} for a failure
     * @return whether the round goes on
     */
    @NotNull
    Next answered(@Nullable final KeyOverrides answer) {
        if (answer == null) {
            this.failures++;
            return this.failures < MAX_FAILURES ? Next.ASK_AGAIN : Next.DONE;
        }
        if (answer.complete()) {
            this.best = answer;
            return Next.DONE;
        }
        this.failures = 0;
        this.partial++;
        if (!this.answered || this.best == null || answer.places() > this.best.places()) {
            this.best = answer;
            this.answered = true;
            this.stale = 0;
        } else {
            this.stale++;
        }
        return this.partial < MAX_PARTIAL && this.stale < MAX_STALE ? Next.ASK_AGAIN : Next.DONE;
    }

    /**
     * Returns the answer that counts.
     *
     * @return the complete or fullest answer of the round, the one shown before when every request failed, or
     *         {@code null} when there is none
     */
    @Nullable
    KeyOverrides best() {
        return this.best;
    }

    /**
     * What follows an answer.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Next {

        /**
         * The server is asked again after a pause.
         */
        ASK_AGAIN,

        /**
         * Nothing is asked before the next change.
         */
        DONE
    }
}
