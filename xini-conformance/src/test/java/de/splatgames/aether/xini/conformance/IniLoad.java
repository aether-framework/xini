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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries one model-level INI load and the ordered facts used by conformance snapshots.
 *
 * @param snapshot resolved model snapshot, loaded or failed
 * @param graph source graph and source-map lineage
 * @param declarations root-file declarations in file order
 * @param diagnostics location-sorted diagnostics of the complete model check
 * @author Erik Pförtner
 * @since 0.1.0
 */
record IniLoad(@NotNull XiniResolvedSnapshot snapshot,
               @NotNull XiniSourceGraph graph,
               @NotNull @Unmodifiable List<Declaration> declarations,
               @NotNull DiagnosticList diagnostics) {

    /**
     * Defensively freezes declarations and rejects null components.
     *
     * @throws NullPointerException if a component or declaration is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    IniLoad {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(graph, "graph");
        declarations = List.copyOf(Objects.requireNonNull(declarations, "declarations"));
        Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Reports whether an error or internal-error diagnostic prevents a conforming result.
     *
     * @return {@code true} when the diagnostic list has an error
     */
    boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }
}
