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

package de.splatgames.aether.xini.conformance;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies deterministic snapshots and invariant checks for directory-form cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
interface CaseSubject {

    /**
     * Reports whether this subject consumes non-neutral manifest host settings.
     *
     * <p>The directory harness rejects a non-neutral host before taking snapshots when the answer is {@code false},
     * so a subject can never silently ignore settings it does not implement.
     *
     * @return {@code true} when non-neutral host settings are supported
     */
    default boolean acceptsHost() {
        return false;
    }

    /**
     * Computes one registered snapshot kind for a case.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return deterministic snapshot text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not produced by the subject
     * @throws Exception if subject processing cannot complete
     */
    @NotNull
    String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) throws Exception;

    /**
     * Computes one byte kind for a case.
     *
     * <p>Byte kinds ({@code saved} and {@code saved-<stem>}) are compared with the expected file as raw bytes. The
     * default produces none, and the harness then fails the case naming the kind.
     *
     * @param subject case and parsed manifest
     * @param kind requested byte kind
     * @return exact bytes of the kind, or {@code null} when the subject does not produce it
     * @throws NullPointerException if an argument is {@code null}
     * @throws Exception if subject processing cannot complete
     */
    default byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind)
            throws Exception {
        return null;
    }

    /**
     * Reports whether the case subject produces at least one effective error.
     *
     * @param subject case and parsed manifest
     * @return {@code true} when the subject has an error
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws Exception if subject processing cannot complete
     */
    boolean hasErrors(@NotNull final ConformanceCase subject) throws Exception;

    /**
     * Applies all invariants owned by the subject to one case.
     *
     * @param subject case and parsed manifest
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws Exception if checking cannot complete
     */
    void check(@NotNull final ConformanceCase subject) throws Exception;
}
