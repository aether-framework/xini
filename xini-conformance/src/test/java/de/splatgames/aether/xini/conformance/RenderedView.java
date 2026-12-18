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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Renders the diagnostics of a conformance load without ever printing a secret.
 *
 * <p>A load whose sources hold no secret word is rendered by the deterministic testing renderer over the real
 * sources. A load whose sources hold the word is not rendered from source lines or message text, which can quote a
 * value: every diagnostic becomes one summary line of severity, code and position, the shape of the facade's own
 * fallback for such a load. The test of the word is the facade's conservative one, a plain search of every source.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RenderedView {

    /**
     * Prevents instantiation of the utility.
     */
    private RenderedView() {
    }

    /**
     * Renders diagnostics with masking.
     *
     * @param graph source graph of the load
     * @param diagnostics accumulated diagnostics
     * @return rendered text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String render(@NotNull final XiniSourceGraph graph, @NotNull final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (!holdsSecretWord(graph)) {
            return HumanRenderer.forTesting().renderToString(DiagnosticList.of(diagnostics), graph.sources());
        }
        final StringBuilder result = new StringBuilder();
        for (final Diagnostic diagnostic : diagnostics) {
            result.append(diagnostic.severity().name().toLowerCase(Locale.ROOT)).append('[')
                    .append(ScriptSnapshots.codeOf(diagnostic)).append("]: diagnostic hidden, the file holds a secret");
            final Span span = diagnostic.anchorSpan();
            if (span != null) {
                final SourceText text = graph.sources().unit(span.unit()).text();
                result.append("\n --> ").append(text.name()).append(':')
                        .append(text.lines().lineOf(span.start()) + 1).append(':')
                        .append(text.lines().column(span.start(), ColumnUnit.CODE_POINT) + 1);
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Reports whether any source of the graph contains the word {@code secret}.
     *
     * @param graph source graph
     * @return whether a source holds the word
     */
    private static boolean holdsSecretWord(@NotNull final XiniSourceGraph graph) {
        for (final SourceUnit unit : graph.sources().units()) {
            if (unit.text().asString().contains("secret")) {
                return true;
            }
        }
        return false;
    }
}
