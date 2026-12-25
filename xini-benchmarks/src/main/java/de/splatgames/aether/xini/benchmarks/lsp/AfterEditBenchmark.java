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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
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
import java.util.concurrent.TimeUnit;

/**
 * Times the first answer of the language server after an edit of a long file that includes another long file.
 *
 * <p>Every measured call changes one line and asks once. A call whose answer is empty fails, because a load that stops
 * early answers nothing and looks fast.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 5, time = 2)
public class AfterEditBenchmark {

    /**
     * Creates the benchmark state.
     */
    public AfterEditBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Changes a line and asks once.
     *
     * @param state the open document
     * @return the size of the answer
     */
    @Benchmark
    public int afterEdit(@NotNull final Editor state) {
        state.edit();
        return state.ask();
    }

    /**
     * Two long documents, the first of them open in an editor host.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @State(Scope.Thread)
    public static class Editor {

        /**
         * The address of the open document.
         */
        @NotNull
        private static final String ROOT_URI = "file:///w/root.xini";

        /**
         * Lines of each document.
         */
        @Param({"5000", "10000"})
        public int lines = 5_000;

        /**
         * What half of the open document consists of: {@code none} for no scripts at all, {@code block} for one
         * {@code script} block, {@code many} for a function and a computed key in every section.
         */
        @Param({"none", "block", "many"})
        public String scripts = "none";

        /**
         * What is asked: {@code key} and {@code type} for completion in data, {@code script} for completion in a
         * script, {@code signature} for the parameters of a call, {@code hover}, {@code diagnostics}, or
         * {@code hints} for what an editor shows between the characters of the lines around a changed line of a
         * script; that one needs scripts.
         */
        @Param({"key", "type", "script", "signature", "hover", "diagnostics", "hints"})
        public String request = "key";

        /**
         * The host, open between setup and teardown.
         */
        @Nullable
        private AnalysisHost host;

        /**
         * The text of the open document up to the line that changes.
         */
        @NotNull
        private String body = "";

        /**
         * The text behind the line that changes, up to the caret.
         */
        @NotNull
        private String line = "";

        /**
         * The text behind the caret.
         */
        @NotNull
        private String rest = "";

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
         * Writes the documents, opens the first one and asks once.
         *
         * @throws IllegalStateException if a parameter has none of its values or the answer is empty
         */
        @Setup(Level.Trial)
        public void setUp() {
            final StringBuilder text = new StringBuilder("#xini 1.1\n#include 'base.xini'\n#scripts allow\n")
                    .append("script {\n    fn helper(first: int, second: int) -> int { first + second }\n");
            if ("block".equals(this.scripts)) {
                for (int function = 0; function < this.lines / 10; function++) {
                    text.append("    fn step_").append(function).append("(a: int, b: int) -> int {\n")
                            .append("        let sum = helper(a, b) + ").append(function).append(";\n")
                            .append("        let twice = sum * 2;\n")
                            .append("        if twice > 10 { twice } else { sum }\n    }\n");
                }
            }
            text.append("}\n");
            final int data = "none".equals(this.scripts) ? 10 : 5;
            for (int section = 0; section < this.lines / 10; section++) {
                text.append("[s").append(section).append("]\n");
                for (int key = 0; key < data - 1; key++) {
                    text.append("key_").append(key).append(" = ").append(key).append('\n');
                }
                if ("many".equals(this.scripts)) {
                    text.append("fn step(a: int, b: int) -> int {\n    let sum = helper(a, b) + key_1;\n")
                            .append("    sum * 2\n}\nsum = ${ helper(key_1, 2) }\n");
                }
            }
            final StringBuilder base = new StringBuilder("#xini 1.1\n");
            for (int section = 0; section < this.lines / 10; section++) {
                base.append("[s").append(section).append("]\n");
                for (int key = 0; key < 9; key++) {
                    base.append("inherited_").append(key).append(": int = ").append(key).append('\n');
                }
            }
            this.body = text.append("[last]\n").toString();
            this.rest = "";
            switch (this.request) {
                case "key", "diagnostics" -> this.line = "";
                case "type" -> this.line = "value: ";
                case "script" -> {
                    this.line = "value = ${ hel";
                    this.rest = " }";
                }
                case "signature" -> {
                    this.line = "value = ${ helper(1, ";
                    this.rest = ") }";
                }
                case "hints" -> {
                    // the line of a function in the middle that an edit changes stands in front of its first line
                    final int middle = this.body.indexOf("    let sum", this.body.length() / 2);
                    final int first = this.body.lastIndexOf("    let sum", middle < 0 ? this.body.length() : middle);
                    if (first < 0) {
                        throw new IllegalStateException("hints need scripts");
                    }
                    final int start = this.body.lastIndexOf('\n', first) + 1;
                    this.line = "";
                    this.rest = this.body.substring(start);
                    this.body = this.body.substring(0, start);
                }
                case "hover" -> {
                    this.line = "val";
                    this.rest = "ue = 1";
                }
                default -> throw new IllegalStateException("unknown request " + this.request);
            }
            final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini", base.toString());
            this.host = AnalysisHost.builder(XiniLanguageFeatures.create()).fileLoader(disk).build();
            this.edits = 0;
            this.edit();
            this.ask();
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
         * Changes the line above the caret.
         */
        void edit() {
            this.edits++;
            this.host().apply(WorkspaceChange.builder()
                    .setOverlay(VfsPath.of(ROOT_URI), this.body + this.changing() + this.line + this.rest + "\n",
                            List.of())
                    .build());
        }

        /**
         * Asks once.
         *
         * @return the size of the answer
         * @throws IllegalStateException if the answer is empty
         */
        int ask() {
            final Analysis analysis = this.host().snapshot();
            final FileId file = analysis.fileId(VfsPath.of(ROOT_URI));
            final FilePosition caret = new FilePosition(file,
                    this.body.length() + this.changing().length() + this.line.length());
            final int size = switch (this.request) {
                case "hover" -> analysis.hover(caret, Cancellation.NONE) == null ? 0 : 1;
                case "signature" -> analysis.signatureHelp(caret, SignatureHelpTrigger.invoked(),
                        Cancellation.NONE) == null ? 0 : 1;
                case "hints" -> analysis.inlayHints(file, this.visible(caret.offset()), Cancellation.NONE).size();
                case "diagnostics" -> analysis.diagnostics(file, Cancellation.NONE).size();
                default -> analysis.completion(caret, CompletionTrigger.invoked(), Cancellation.NONE).items().size();
            };
            if (size == 0) {
                throw new IllegalStateException("nothing was answered for " + this.request);
            }
            return size;
        }

        /**
         * Returns the part of the document that an editor of sixty lines shows around a place.
         *
         * @param offset the place
         * @return the range of the lines
         */
        @NotNull
        private TextRange visible(final int offset) {
            final String text = this.body + this.changing() + this.line + this.rest;
            int start = offset;
            int end = offset;
            for (int count = 0; count < 30; count++) {
                start = Math.max(0, text.lastIndexOf('\n', start - 1));
                final int next = text.indexOf('\n', end + 1);
                end = next < 0 ? text.length() : next;
            }
            return TextRange.of(start, end);
        }

        /**
         * Returns the line that every edit changes. In data its value does not fit its type, so there is one error to
         * report; in a script it is a call.
         *
         * @return the line
         */
        @NotNull
        private String changing() {
            return "hints".equals(this.request) ? "let edited = helper(1, " + this.edits % 2 + ");\n"
                    : "edit: int = no" + this.edits % 2 + "\n";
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
