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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Builds multi-file loads of quantity declarations and reads their accumulated model diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuantityFixtures {

    /**
     * Prevents instantiation of the static helper.
     */
    private QuantityFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a load whose root is {@code input.xini}.
     *
     * @param namesAndTexts alternating resource names and source texts
     * @return load fixture
     */
    @NotNull
    public static ModelLoads.Load load(@NotNull final String... namesAndTexts) {
        return load(options -> options, namesAndTexts);
    }

    /**
     * Builds a load whose root is {@code input.xini} with transformed options.
     *
     * @param configure option transformation
     * @param namesAndTexts alternating resource names and source texts
     * @return load fixture
     */
    @NotNull
    public static ModelLoads.Load load(@NotNull final UnaryOperator<XiniLoadOptions> configure,
                                @NotNull final String... namesAndTexts) {
        final Map<String, String> sources = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            sources.put(namesAndTexts[index], namesAndTexts[index + 1]);
        }
        return ModelLoads.files(sources, "input.xini", configure);
    }

    /**
     * Returns the key of one loaded file.
     *
     * @param load fixture
     * @param name resource name relative to the memory root
     * @return file key
     */
    @NotNull
    public static FileKey file(@NotNull final ModelLoads.Load load, @NotNull final String name) {
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        for (final XiniDocument document : graph.documents()) {
            if (document.image() != null && document.image().resource().canonical().equals("mem:/" + name)) {
                return new FileKey(load.key(), document.image().resource());
            }
        }
        throw new AssertionError("file not loaded: " + name);
    }

    /**
     * Demands the whole model and returns every accumulated diagnostic.
     *
     * @param load fixture
     * @return diagnostics in accumulation order
     */
    @NotNull
    public static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Returns the codes of every accumulated diagnostic.
     *
     * @param load fixture
     * @return code identifiers in accumulation order
     */
    @NotNull
    static List<String> codes(@NotNull final ModelLoads.Load load) {
        return diagnostics(load).stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Returns the one diagnostic with a code.
     *
     * @param load fixture
     * @param code code identifier
     * @return the diagnostic
     */
    @NotNull
    static Diagnostic only(@NotNull final ModelLoads.Load load, @NotNull final String code) {
        final List<Diagnostic> found = diagnostics(load).stream()
                .filter(diagnostic -> diagnostic.code().id().equals(code)).toList();
        if (found.size() != 1) {
            throw new AssertionError("expected exactly one " + code + " but found " + found.size());
        }
        return Objects.requireNonNull(found.getFirst());
    }

    /**
     * Names the resource that holds the anchor of a diagnostic.
     *
     * @param load fixture
     * @param diagnostic diagnostic to place
     * @return resource display name
     */
    @NotNull
    static String sourceOf(@NotNull final ModelLoads.Load load, @NotNull final Diagnostic diagnostic) {
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        return graph.sources().unit(diagnostic.anchorSpan().unit()).text().name();
    }
}
