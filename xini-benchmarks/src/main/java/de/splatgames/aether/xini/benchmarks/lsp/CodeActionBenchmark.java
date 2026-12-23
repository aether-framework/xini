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
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.source.text.TextRange;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Times the quick fixes of a long file with twenty mistakes, or with twenty unused variables and functions. An
 * editor asks for them at each move of the caret.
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
public class CodeActionBenchmark {

    /**
     * Creates the benchmark state.
     */
    public CodeActionBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Asks at a mistake of an unchanged file.
     *
     * @param state the open document
     * @return the number of actions
     */
    @Benchmark
    public int atCaret(@NotNull final Editor state) {
        return state.ask(Set.of()).size();
    }

    /**
     * Changes a line of the file and asks at a mistake.
     *
     * @param state the open document
     * @return the number of actions
     */
    @Benchmark
    public int afterEdit(@NotNull final Editor state) {
        state.edit();
        return state.ask(Set.of()).size();
    }

    /**
     * Asks for the action that applies every certain fix of the file.
     *
     * @param state the open document
     * @return the number of actions
     */
    @Benchmark
    public int fixAll(@NotNull final Editor state) {
        return state.ask(Set.of(CodeActionKind.SOURCE_FIX_ALL)).size();
    }

    /**
     * A long document open in an editor host, with the caret at its last mistake.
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
        private static final String URI = "file:///w/root.xini";

        /**
         * Number of mistakes in the document.
         */
        private static final int MISTAKES = 20;

        /**
         * Lines of the document.
         */
        @Param({"2000", "5000", "10000"})
        public int lines = 5_000;

        /**
         * Whether the document has unused names in place of the mistakes.
         */
        @Param({"false", "true"})
        public boolean unused;

        /**
         * The host, open between setup and teardown.
         */
        @Nullable
        private AnalysisHost host;

        /**
         * The text of the document without the line that changes.
         */
        @NotNull
        private String body = "";

        /**
         * The offset of the last mistake.
         */
        private int caret;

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
         *
         * @throws IllegalStateException if no action is offered
         */
        @Setup(Level.Trial)
        public void setUp() {
            final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\n")
                    .append("script { fn wide(x: long) -> long = x; }\nn: int = 3\n");
            for (int idle = 0; this.unused && idle < MISTAKES; idle++) {
                text.append("script { fn idle_").append(idle).append("(x: int) -> int = x; }\n");
            }
            final int sections = this.lines / 10;
            for (int section = 0; section < sections; section++) {
                text.append("[s").append(section).append("]\n");
                for (int key = 0; key < 9; key++) {
                    text.append("key_").append(key).append(" = ");
                    if (key == 8 && section % Math.max(1, sections / MISTAKES) == 0) {
                        this.caret = text.length() + (this.unused ? "${ let " : "${ wide(").length();
                        text.append(this.unused ? "${ let extra = 2; 1 }" : "${ wide(root.n) }");
                    } else {
                        text.append(key);
                    }
                    text.append('\n');
                }
            }
            this.body = text.toString();
            this.host = AnalysisHost.builder(XiniLanguageFeatures.create()).build();
            this.edits = 0;
            this.show("");
            if (this.ask(Set.of()).isEmpty()
                    || this.unused != this.ask(Set.of(CodeActionKind.SOURCE_FIX_ALL)).isEmpty()) {
                throw new IllegalStateException("the document offers no action");
            }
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
         * Changes the last line.
         */
        void edit() {
            this.edits++;
            this.show("edit = " + this.edits % 2 + "\n");
        }

        /**
         * Asks for the actions at the caret.
         *
         * @param only the kinds to ask for
         * @return the answer
         */
        @NotNull
        List<CodeAction> ask(@NotNull final Set<CodeActionKind> only) {
            final Analysis analysis = this.host().snapshot();
            return analysis.codeActions(CodeActionRequest.of(analysis.fileId(VfsPath.of(URI)),
                    TextRange.of(this.caret, this.caret)).withOnly(only), Cancellation.NONE);
        }

        /**
         * Puts the document with further lines into the host.
         *
         * @param below lines behind the document
         */
        private void show(@NotNull final String below) {
            this.host().apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of(URI), this.body + below, List.of())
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
