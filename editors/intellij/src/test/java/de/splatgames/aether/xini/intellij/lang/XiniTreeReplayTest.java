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

package de.splatgames.aether.xini.intellij.lang;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenBuilder;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the replayed nodes are those of the parser.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The replay of a tree")
class XiniTreeReplayTest {

    /**
     * Name of the texts written in this test.
     */
    @NotNull
    private static final SampleFiles.Sample OWN = new SampleFiles.Sample("own text", "x.xini", "", false);

    /**
     * Replays a tree and compares it with the parser's nodes and tokens.
     *
     * @param root root of the tree
     * @param text text of the tree
     * @param path name of the text for a failure
     */
    private static void assertReplays(@NotNull final SyntaxNode root, @NotNull final String text,
                                      @NotNull final String path) {
        final Recorder recorder = new Recorder();
        XiniTreeReplay.play(root, recorder);
        assertTrue(recorder.open.isEmpty(), path);
        ParserNodes.assertSame(root, recorder.nodes, text, path);
        final List<String> tokens = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            if (!token.range().isEmpty()) {
                tokens.add(token.kind().name());
            }
        }
        assertEquals(tokens, recorder.tokens, path);
    }

    @Test
    @DisplayName("has the kinds, ranges and order of every sample file")
    void replaysEverySample() {
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            assertReplays(sample.parse(), sample.text(), sample.path());
        }
    }

    @Test
    @DisplayName("survives a file that ends anywhere")
    void replaysEveryPrefix() {
        for (final SampleFiles.Sample sample : SampleFiles.ten()) {
            for (int length = 0; length < sample.text().length(); length++) {
                final String prefix = sample.text().substring(0, length);
                assertReplays(sample.parse(prefix), prefix, sample.path() + " until " + length);
                XiniRoundTripTest.assertCovers(sample, prefix);
            }
        }
    }

    @ParameterizedTest
    @DisplayName("survives a broken text")
    @ValueSource(strings = {"", " ", "\n\n", "# only a comment", "a = \uD800", "\uDC00", "a\0b = \0", "[", "]", "= 1",
            "a = [1, , 2]", "a = {", "int = 5\n", "[s\na = 1", "f() -> {\n", "\u001A", "a = 1\u001A\n"})
    void replaysBrokenText(@NotNull final String text) {
        assertReplays(OWN.parse(text), text, OWN.path());
        XiniRoundTripTest.assertCovers(OWN, text);
    }

    @Test
    @DisplayName("needs no deep stack for 5,000 open brackets")
    void replaysDeepNesting() {
        final String text = "a = " + "[".repeat(5_000);
        assertReplays(OWN.parse(text), text, OWN.path());
        XiniRoundTripTest.assertCovers(OWN, text);
    }

    @Test
    @DisplayName("needs no deep stack for a tree of 100,000 levels")
    void replaysDeepTree() {
        final GreenBuilder builder = GreenBuilder.create();
        final int depth = 100_000;
        for (int level = 0; level < depth; level++) {
            builder.startNode(XiniKind.KINDS.kind(XiniKind.ERROR));
        }
        builder.token(XiniKind.KINDS.kind(XiniKind.L_BRACKET), "[");
        for (int level = 0; level < depth; level++) {
            builder.finishNode();
        }
        final Recorder recorder = new Recorder();
        XiniTreeReplay.play(SyntaxTree.detached(builder.finish()).root(), recorder);
        assertEquals(depth, recorder.nodes.size());
        assertEquals(new ParserNodes.Node("ERROR", depth - 2, 0, 1), recorder.nodes.getLast());
    }

    @Test
    @DisplayName("puts a node without a token at the token behind it or else at the end of the one before it")
    void placesEmptyNodes() {
        final SyntaxKind error = XiniKind.KINDS.kind(XiniKind.ERROR);
        final SyntaxKind bracket = XiniKind.KINDS.kind(XiniKind.L_BRACKET);
        final List<GreenTrivia> blank = List.of(new GreenTrivia(XiniKind.KINDS.kind(XiniKind.WHITESPACE), "  "));
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(error);
        builder.startNode(error);
        builder.finishNode();
        builder.token(bracket, "[", blank, blank);
        builder.startNode(error);
        builder.finishNode();
        builder.token(bracket, "[", blank, blank);
        builder.startNode(error);
        builder.finishNode();
        builder.finishNode();
        final Recorder recorder = new Recorder();
        XiniTreeReplay.play(SyntaxTree.detached(builder.finish()).root(), recorder);
        assertEquals(List.of(
                new ParserNodes.Node("ERROR", -1, 2, 8),
                new ParserNodes.Node("ERROR", 0, 2, 2),
                new ParserNodes.Node("ERROR", 0, 7, 7),
                new ParserNodes.Node("ERROR", 0, 8, 8)), recorder.nodes);
    }

    @Test
    @DisplayName("meets nodes without a character and nodes with nothing but an error in the samples")
    void samplesHoldTheRareNodes() {
        int empty = 0;
        int errors = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            for (final ParserNodes.Node node : ParserNodes.of(sample.parse())) {
                empty += node.start() == node.end() ? 1 : 0;
                errors += node.kind().equals("ERROR") ? 1 : 0;
            }
        }
        assertTrue(empty >= 100, "only " + empty + " nodes without a character");
        assertTrue(errors >= 100, "only " + errors + " nodes with an error");
    }

    /**
     * Writes down what the replay plays.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Recorder implements XiniTreeReplay.Sink {

        /**
         * Nodes in the order of their beginnings.
         */
        @NotNull
        private final List<ParserNodes.Node> nodes = new ArrayList<>();

        /**
         * Kinds of the tokens.
         */
        @NotNull
        private final List<String> tokens = new ArrayList<>();

        /**
         * Positions of the nodes that have not ended.
         */
        @NotNull
        private final Deque<Integer> open = new ArrayDeque<>();

        /**
         * Offset of the last beginning or end.
         */
        private int last;

        @Override
        public void open(@NotNull final SyntaxKind kind, final int start) {
            this.moveTo(start);
            final int parent = this.open.isEmpty() ? -1 : this.open.peek();
            this.open.push(this.nodes.size());
            this.nodes.add(new ParserNodes.Node(kind.name(), parent, start, -1));
        }

        @Override
        public void token(@NotNull final SyntaxKind kind) {
            this.tokens.add(kind.name());
        }

        @Override
        public void close(final int end) {
            this.moveTo(end);
            final int position = this.open.pop();
            final ParserNodes.Node node = this.nodes.get(position);
            this.nodes.set(position, new ParserNodes.Node(node.kind(), node.parent(), node.start(), end));
        }

        /**
         * Checks that the offsets never go back.
         *
         * @param offset offset of the next beginning or end
         */
        private void moveTo(final int offset) {
            assertTrue(offset >= this.last, () -> offset + " after " + this.last);
            this.last = offset;
        }
    }
}
