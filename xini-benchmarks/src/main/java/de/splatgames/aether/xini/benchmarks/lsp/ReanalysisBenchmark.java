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

package de.splatgames.aether.xini.benchmarks.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures editor re-analysis after one edit in a flat include graph of 1, 16 or 256 files.
 * The score is milliseconds per edit and diagnostics request of the root, setup excluded.
 *
 * <p>The analysis host runs the XINI language features over a disk of {@code file:///w/part_N.xini} files from
 * {@link BenchmarkTexts#includeGraph(int)}; the root {@code file:///w/root.xini} is an open document, an overlay.
 * {@link #editLeaf(Editor)} changes the last part, {@link #editRoot(Editor)} the root; with one file both edit the
 * root. Each edit alternates its text, so every call is a new revision, and then requests the diagnostics of the
 * root. The fixture has none, so the result is 0; the host publishes a failing provider as a diagnostic instead of
 * throwing, which makes the empty list the proof that analysis succeeded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BenchmarkTexts#includeGraph(int)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ReanalysisBenchmark {

    /**
     * Canonical URI of the root document.
     */
    @NotNull
    static final String ROOT_URI = "file:///w/root.xini";

    /**
     * Directory URI of the workspace, with its closing slash.
     */
    @NotNull
    private static final String WORKSPACE = "file:///w/";

    /**
     * Creates benchmark state for JMH.
     */
    public ReanalysisBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Edits {@code key_0} of the last part, or the root when the graph has one file, and re-analyses the root.
     *
     * @param state the host and the graph
     * @return the number of diagnostics of the root, 0
     */
    @Benchmark
    public int editLeaf(@NotNull final Editor state) {
        final boolean flip = state.flip();
        if (state.files == 1) {
            state.overlay(ROOT_URI, state.rootText(flip));
        } else {
            state.overlay(leafUri(state.files), state.leafText(flip));
        }
        return state.rootDiagnostics();
    }

    /**
     * Edits the root and re-analyses it.
     *
     * @param state the host and the graph
     * @return the number of diagnostics of the root, 0
     */
    @Benchmark
    public int editRoot(@NotNull final Editor state) {
        state.overlay(ROOT_URI, state.rootText(state.flip()));
        return state.rootDiagnostics();
    }

    /**
     * Returns the URI the leaf edit targets.
     *
     * @param files number of files in the graph
     * @return the URI of the last part, or of the root for one file
     */
    @NotNull
    static String leafUri(final int files) {
        return files == 1 ? ROOT_URI : WORKSPACE + "part_" + (files - 1) + ".xini";
    }

    /**
     * Holds the analysis host, its disk and the texts the edits alternate between.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #editLeaf(Editor)
     */
    @State(Scope.Thread)
    public static class Editor {

        /**
         * Number of files in the graph, root included.
         */
        @Param({"1", "16", "256"})
        public int files = 1;

        /**
         * Disk of the parts; empty before setup.
         */
        @NotNull
        private MapFileLoader loader = new MapFileLoader();

        /**
         * Host; {@code null} before setup and after teardown.
         */
        @Nullable
        private AnalysisHost host;

        /**
         * Root text of the graph.
         */
        @NotNull
        private String root = "";

        /**
         * Disk text of the last part, or the root text for one file.
         */
        @NotNull
        private String leaf = "";

        /**
         * Number of edits made; its parity selects the text.
         */
        private long edits;

        /**
         * Creates benchmark state for JMH.
         */
        public Editor() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Puts the parts on the disk, opens the root as an overlay and requests its diagnostics once.
         *
         * @throws IllegalArgumentException if {@code files} is outside 1 to 256
         */
        @Setup(Level.Trial)
        public void setUp() {
            final Map<String, String> graph = BenchmarkTexts.includeGraph(this.files);
            final MapFileLoader disk = new MapFileLoader();
            final String rootText = Objects.requireNonNull(graph.get(BenchmarkTexts.ROOT_NAME), "root");
            for (final Map.Entry<String, String> file : graph.entrySet()) {
                if (!BenchmarkTexts.ROOT_NAME.equals(file.getKey())) {
                    disk.put(WORKSPACE + file.getKey(), file.getValue());
                }
            }
            this.loader = disk;
            this.root = rootText;
            final String last = graph.get(leafUri(this.files).substring(WORKSPACE.length()));
            this.leaf = last == null ? rootText : last;
            this.edits = 0;
            this.host = AnalysisHost.builder(XiniLanguageFeatures.create()).fileLoader(disk).build();
            this.overlay(ROOT_URI, rootText);
            this.rootDiagnostics();
        }

        /**
         * Closes the host. Safe to call twice and after a failed setup.
         */
        @TearDown(Level.Trial)
        public void tearDown() {
            final AnalysisHost open = this.host;
            this.host = null;
            if (open != null) {
                open.close();
            }
        }

        /**
         * Returns whether the next edit writes the changed text, and counts the edit.
         *
         * @return {@code true} on the first edit, then alternating
         */
        boolean flip() {
            final boolean changed = this.edits % 2 == 0;
            this.edits++;
            return changed;
        }

        /**
         * Returns the root text with or without the extra line {@code edit = 1}; without it, the line reads
         * {@code edit = 0}.
         *
         * @param changed whether to write the value 1
         * @return the root text with an {@code edit} key in {@code [root]}
         */
        @NotNull
        String rootText(final boolean changed) {
            return this.root + (changed ? "edit = 1\n" : "edit = 0\n");
        }

        /**
         * Returns the leaf text with {@code key_0} set to 1 or back to 0.
         *
         * @param changed whether to write the value 1
         * @return the leaf text
         */
        @NotNull
        String leafText(final boolean changed) {
            return changed ? this.leaf.replace("key_0 = 0\n", "key_0 = 1\n") : this.leaf;
        }

        /**
         * Opens or replaces the overlay of a document.
         *
         * @param uri canonical document URI
         * @param text complete overlay text
         * @throws IllegalStateException if setup has not run or teardown has
         */
        void overlay(@NotNull final String uri, @NotNull final String text) {
            this.host().apply(WorkspaceChange.builder().setOverlay(VfsPath.of(uri), text, List.of()).build());
        }

        /**
         * Analyses the current revision and counts the diagnostics of the root.
         *
         * @return the number of diagnostics
         * @throws IllegalStateException if setup has not run or teardown has
         */
        int rootDiagnostics() {
            final Analysis analysis = this.host().snapshot();
            return analysis.diagnostics(analysis.fileId(VfsPath.of(ROOT_URI)), Cancellation.NONE).size();
        }

        /**
         * Returns the disk of the parts.
         *
         * @return the loader
         */
        @NotNull
        MapFileLoader loader() {
            return this.loader;
        }

        /**
         * Returns the host.
         *
         * @return the host
         * @throws IllegalStateException if setup has not run or teardown has
         */
        @NotNull
        AnalysisHost host() {
            final AnalysisHost open = this.host;
            if (open == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return open;
        }
    }
}
