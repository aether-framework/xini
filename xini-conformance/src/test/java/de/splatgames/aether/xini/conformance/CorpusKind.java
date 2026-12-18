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

import de.splatgames.aether.nodes.testkit.corpus.SnapshotFunction;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Couples one corpus snapshot kind with the error predicate for its subject.
 *
 * @param snapshot deterministic snapshot function
 * @param hasErrors predicate used to enforce {@code :ok} and {@code :error} marks
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CorpusKind(@NotNull SnapshotFunction snapshot, @NotNull Predicate<String> hasErrors) {

    /**
     * Rejects null corpus-kind components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    CorpusKind {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(hasErrors, "hasErrors");
    }
}
