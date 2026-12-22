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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * One load after the model check, as the secret rules see it.
 *
 * @param load load with its evaluator and key
 * @param graph source graph
 * @param diagnostics model diagnostics
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record CheckedLoad(@NotNull ModelLoads.Load load, @NotNull XiniSourceGraph graph,
                   @NotNull DiagnosticList diagnostics) {

    /**
     * Name of the root file.
     */
    static final String ROOT = "a.xini";

    /**
     * Checks one file.
     *
     * @param text text of the root
     * @return the checked load
     */
    @NotNull
    static CheckedLoad of(@NotNull final String text) {
        return of(ModelLoads.load(ROOT, text));
    }

    /**
     * Checks several files.
     *
     * @param files texts by name, with the root {@link #ROOT} among them
     * @return the checked load
     */
    @NotNull
    static CheckedLoad of(@NotNull final Map<String, String> files) {
        return of(ModelLoads.files(files, ROOT, UnaryOperator.identity()));
    }

    /**
     * Checks a load.
     *
     * @param load load to check
     * @return the checked load
     */
    @NotNull
    static CheckedLoad of(@NotNull final ModelLoads.Load load) {
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        return new CheckedLoad(load, load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                DiagnosticList.of(diagnostics));
    }

    /**
     * Searches the files of the load.
     *
     * @return its hits
     */
    @NotNull
    SecretHits hits() {
        return SecretHits.of(this.graph, Cancellation.NONE);
    }

    /**
     * Judges the load.
     *
     * @return a new judge
     */
    @NotNull
    SecretJudge judge() {
        return this.judge(this.diagnostics, Cancellation.NONE);
    }

    /**
     * Judges the load as if it had other diagnostics.
     *
     * @param found diagnostics
     * @param cancellation token to check
     * @return a new judge
     */
    @NotNull
    SecretJudge judge(@NotNull final DiagnosticList found, @NotNull final Cancellation cancellation) {
        return SecretJudge.of(this.graph, this.load.evaluator(), this.load.key(), found, cancellation);
    }
}
