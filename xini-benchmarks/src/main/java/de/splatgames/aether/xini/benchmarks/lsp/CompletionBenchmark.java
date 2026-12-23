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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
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
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Times completion outside scripts in a long file that includes a file with keys of its own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class CompletionBenchmark {

    /**
     * Creates the benchmark state.
     */
    public CompletionBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Asks a second time at the same place of an unchanged file.
     *
     * @param state the open document
     * @return the number of items
     */
    @Benchmark
    public int warm(@NotNull final Editor state) {
        return state.complete().items().size();
    }

    /**
     * Changes a line of the file and asks.
     *
     * @param state the open document
     * @return the number of items
     */
    @Benchmark
    public int afterEdit(@NotNull final Editor state) {
        state.edit();
        return state.complete().items().size();
    }

    /**
     * Resolves the first item that has something to resolve.
     *
     * @param state the open document
     * @return the details, or {@code null} where no item has any
     */
    @Benchmark
    @Nullable
    public CompletionDetails resolve(@NotNull final Editor state) {
        return state.resolve();
    }

    /**
     * A long document open in an editor host, with the caret at one kind of place.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @State(Scope.Thread)
    public static class Editor {

        /**
         * The address of the document.
         */
        @NotNull
        private static final String ROOT_URI = "file:///w/root.xini";

        /**
         * Lines of the document.
         */
        @Param({"5000", "10000"})
        public int lines = 5_000;

        /**
         * What the caret stands at: {@code key}, {@code section}, {@code unit} or {@code type}.
         */
        @Param({"key", "section", "unit", "type"})
        public String site = "key";

        /**
         * The host, open between setup and teardown.
         */
        @Nullable
        private AnalysisHost host;

        /**
         * The text of the document without the line the caret stands in.
         */
        @NotNull
        private String body = "";

        /**
         * The line of the caret, up to the caret.
         */
        @NotNull
        private String line = "";

        /**
         * The item data that {@link #resolve()} asks for.
         */
        @Nullable
        private String data;

        /**
         * Edits so far.
         */
        private long edits;

        /**
         * Creates the state.
         */
        public Editor() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Writes the document, opens it and asks once.
         * @throws IllegalStateException if the site is none of the four
         */
        @Setup(Level.Trial)
        public void setUp() {
            final StringBuilder text = new StringBuilder("#xini 1\n#include 'base.xini'\n")
                    .append("unit Ticks: long { t = 1, sec = 20t }\n");
            for (int section = 0; section < this.lines / 10; section++) {
                text.append("[s").append(section).append("]\n");
                for (int key = 0; key < 9; key++) {
                    text.append("key_").append(key).append(" = ").append(key).append('\n');
                }
            }
            final StringBuilder base = new StringBuilder("#xini 1\n[s0]\n");
            for (int key = 0; key < 20; key++) {
                base.append("inherited_").append(key).append(": int = ").append(key).append('\n');
            }
            this.body = text.append("[s0]\n").toString();
            this.line = switch (this.site) {
                case "key" -> "";
                case "section" -> "[s1";
                case "unit" -> "pause: Ticks = 5";
                case "type" -> "value: ";
                default -> throw new IllegalStateException("unknown site " + this.site);
            };
            final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini", base.toString());
            this.host = AnalysisHost.builder(XiniLanguageFeatures.create()).fileLoader(disk).build();
            this.edits = 0;
            this.show("");
            this.data = this.complete().items().stream()
                    .map(CompletionItem::data)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }

        /**
         * Closes the host.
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
         * Changes a line above the caret.
         */
        void edit() {
            this.edits++;
            this.show("edit = " + this.edits % 2 + "\n");
        }

        /**
         * Asks for the items at the caret.
         *
         * @return the answer
         */
        @NotNull
        CompletionList complete() {
            final Analysis analysis = this.host().snapshot();
            final int caret = this.body.length() + this.line.length() + (this.edits == 0 ? 0 : "edit = 0\n".length());
            return analysis.completion(new FilePosition(analysis.fileId(VfsPath.of(ROOT_URI)), caret),
                    CompletionTrigger.invoked(), Cancellation.NONE);
        }

        /**
         * Resolves the item found during setup.
         *
         * @return its details, or {@code null} where no item of the place has any
         */
        @Nullable
        CompletionDetails resolve() {
            final String resolved = this.data;
            if (resolved == null) {
                return null;
            }
            final Analysis analysis = this.host().snapshot();
            return analysis.resolveCompletion(analysis.fileId(VfsPath.of(ROOT_URI)), resolved, Cancellation.NONE);
        }

        /**
         * Puts the document with further lines into the host.
         *
         * @param above lines in front of the line of the caret
         */
        private void show(@NotNull final String above) {
            this.host().apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of(ROOT_URI), this.body + above + this.line + "\n", List.of())
                    .build());
        }

        /**
         * Returns the open host.
         *
         * @return the host
         * @throws IllegalStateException if {@link #setUp()} has not run
         */
        @NotNull
        private AnalysisHost host() {
            final AnalysisHost open = this.host;
            if (open == null) {
                throw new IllegalStateException("setUp has not run");
            }
            return open;
        }
    }
}
