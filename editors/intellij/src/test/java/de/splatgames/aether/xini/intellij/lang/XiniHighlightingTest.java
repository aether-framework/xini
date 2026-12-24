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

import com.intellij.core.CoreApplicationEnvironment;
import com.intellij.lexer.Lexer;
import com.intellij.lexer.LexerBase;
import com.intellij.lexer.RestartableLexer;
import com.intellij.lexer.TokenIterator;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.editor.ex.util.SegmentArrayWithData;
import com.intellij.openapi.editor.impl.DocumentImpl;
import com.intellij.openapi.editor.impl.DocumentWriteAccessGuard;
import com.intellij.openapi.editor.highlighter.HighlighterClient;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the lexer of the editor inside the platform's highlighter, which decides where to start it again after a key
 * and when to stop it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The colours of the editor after a change")
class XiniHighlightingTest {

    /**
     * Platform of the documents.
     */
    private static PlatformProject platform;

    @BeforeAll
    static void start() {
        platform = new PlatformProject();
        // A document asks this point before every change.
        CoreApplicationEnvironment.registerApplicationExtensionPoint(DocumentWriteAccessGuard.EP_NAME,
                DocumentWriteAccessGuard.class);
    }

    @AfterAll
    static void stop() {
        platform.close();
    }

    /**
     * Returns a script block of functions.
     *
     * @param lines number of lines in the block
     * @return the text
     */
    @NotNull
    private static String script(final int lines) {
        final StringBuilder text = new StringBuilder("#xini 1\nscript {\n");
        for (int line = 0; line < lines; line++) {
            text.append("    fn f").append(line).append("() -> int { let a = (1 + 2) * 3 - max(4, 5); a }\n");
        }
        return text.append("}\n").toString();
    }

    /**
     * Returns sections with keys.
     *
     * @param lines number of lines
     * @return the text
     */
    @NotNull
    private static String data(final int lines) {
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int line = 0; line < lines; line++) {
            text.append(line % 10 == 0 ? "[section" + line + "]\n" : "key" + line + ": string = \"let a value\" ; c\n");
        }
        return text.toString();
    }

    @Test
    @DisplayName("needs only the lines around a key in the middle of a long file")
    void relexesLinesOfALongFile() {
        assertTimeoutPreemptively(Duration.ofMinutes(4), () -> {
            for (final int lines : new int[]{5_000, 50_000}) {
                for (final String text : List.of(script(lines), data(lines))) {
                    final Editing editing = new Editing("x.xini", text);
                    final int place = editing.text().indexOf("let a", editing.text().length() / 2) + 5;
                    for (final String key : List.of("b", "c", " ", "1")) {
                        editing.scanned = 0;
                        editing.insert(place, key);
                        assertTrue(editing.scanned < 400,
                                lines + " lines, " + editing.scanned + " characters scanned");
                    }
                    editing.assertFresh("after typing");
                }
            }
        });
    }

    @Test
    @DisplayName("change up to the bracket that a line further down opens or closes")
    void followsABracketFurtherDown() {
        assertTimeoutPreemptively(Duration.ofMinutes(1), () -> {
            for (final String text : List.of(
                    "#xini 1\nscript {\nfn f() -> int {\n1\n}\n@\n\n[s]\nk = 1\nm = 2\n@\n",
                    "#xini 1\na = [\n1,\n2\n@\n\n[s]\nk = 1\nm = 2\n@\n",
                    "#xini 1\na = ${\n1 +\n2\n@\nb = 1\n[s]\nk = 1\n@\n",
                    "#xini 1\nfn f() -> int {\n1\n@\nb = 1\n[s]\nk = 1\n@\n")) {
                final String bracket = text.contains("= [") ? "]" : "}";
                for (int place = text.indexOf('@'); place >= 0; place = text.indexOf('@', place + 1)) {
                    final int offset = text.substring(0, place).replace("@", "").length();
                    final Editing editing = new Editing("x.xini", text.replace("@", ""));
                    editing.insert(offset, bracket);
                    editing.assertFresh("bracket added at " + offset);
                    editing.delete(offset, offset + 1);
                    editing.assertFresh("bracket removed at " + offset);
                }
            }
        });
    }

    @ParameterizedTest
    @ValueSource(longs = {20_261_223L, 1L, 2L, 3L, 4L})
    @DisplayName("are those of a fresh start after every one of many changes")
    void staysEqualToAFreshStart(final long seed) {
        final Random random = new Random(seed);
        final List<String> pieces = List.of("a", " ", "\n", "{", "}", "(", ")", "[", "]", "\"", "\"\"\"", "\\{", "'",
                "'''", "/*", "*/", "//", "#", "=", ":", "$", "fn ", "script {\n", "#xini 1\n", "#!x\n", "x = ${ ",
                "0x", "\"a \\{ 1 + 2 } b\"", ";", "-> ", "#if 1\n", "#endif\n", ".", "secret ", "20t",
                "{ t = 1, sec = 20t }");
        final List<SampleFiles.Sample> samples = new ArrayList<>(SampleFiles.ten());
        SampleFiles.all().stream()
                .filter((@NotNull final SampleFiles.Sample sample) -> sample.text().contains("script {")
                        && sample.text().length() < 4_000)
                .limit(20)
                .forEach(samples::add);
        samples.add(new SampleFiles.Sample("generated", "g.xini", script(30), false));
        samples.add(new SampleFiles.Sample("ini", "g.ini", "#xini 1\na = 1\n[s]\nb = 2 ; c\n// d\nc = [1]\n", false));
        assertTimeoutPreemptively(Duration.ofMinutes(4), () -> {
            for (final SampleFiles.Sample sample : samples) {
                final Editing editing = new Editing(sample.name(), sample.text());
                for (int change = 0; change < 120; change++) {
                    final int length = editing.text().length();
                    final int at = random.nextInt(length + 1);
                    final String what;
                    if (random.nextInt(3) == 0 && length > 0) {
                        final int start = Math.min(at, length - 1);
                        final int end = Math.min(length, start + 1 + random.nextInt(random.nextBoolean() ? 3 : 30));
                        what = "delete " + start + ".." + end;
                        editing.delete(start, end);
                    } else {
                        final String piece = pieces.get(random.nextInt(pieces.size()));
                        what = "insert " + piece + " at " + at;
                        editing.insert(at, piece);
                    }
                    editing.assertFresh(sample.path() + ", change " + change + ": " + what);
                }
            }
        });
    }

    /**
     * A document and the platform's highlighter of it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Editing {

        /**
         * Name of the file.
         */
        @NotNull
        private final String name;

        /**
         * The document.
         */
        @NotNull
        private final DocumentImpl document;

        /**
         * The highlighter, which is told of every change.
         */
        @NotNull
        private final Highlighter highlighter;

        /**
         * Number of characters in the tokens the lexer has produced since the last reset.
         */
        private long scanned;

        /**
         * Highlights a text.
         *
         * @param name name of the file
         * @param text its text
         */
        private Editing(@NotNull final String name, @NotNull final String text) {
            this.name = name;
            this.document = new DocumentImpl(text, false, true);
            this.highlighter = new Highlighter(new Counting(new XiniColorLexer(name, false)));
            // It repaints its editor after a change; there is none to repaint.
            this.highlighter.setEditor((HighlighterClient) Proxy.newProxyInstance(
                    HighlighterClient.class.getClassLoader(), new Class<?>[]{HighlighterClient.class},
                    (proxy, method, arguments) -> "getDocument".equals(method.getName()) ? this.document : null));
            this.highlighter.setText(text);
            this.document.addDocumentListener(this.highlighter);
        }

        /**
         * Returns the text of the document.
         *
         * @return the text
         */
        @NotNull
        private String text() {
            return this.document.getText();
        }

        /**
         * Inserts into the document.
         *
         * @param offset place
         * @param piece text to insert
         */
        private void insert(final int offset, @NotNull final String piece) {
            this.document.insertString(offset, piece);
        }

        /**
         * Deletes from the document.
         *
         * @param start first offset
         * @param end offset after the last
         */
        private void delete(final int start, final int end) {
            this.document.deleteString(start, end);
        }

        /**
         * Compares the highlighter with one that sees the text for the first time.
         *
         * @param message what was done
         */
        private void assertFresh(@NotNull final String message) {
            final Editing fresh = new Editing(this.name, this.text());
            assertEquals(fresh.highlighter.tokens(), this.highlighter.tokens(), message + "\n" + this.text());
        }

        /**
         * The lexer of the editor, with a count of what it produces.
         *
         * @author Erik Pförtner
         * @since 0.2.0
         */
        private final class Counting extends LexerBase implements RestartableLexer {

            /**
             * The counted lexer.
             */
            @NotNull
            private final Lexer lexer;

            /**
             * Counts the tokens of a lexer.
             *
             * @param lexer the lexer
             */
            private Counting(@NotNull final Lexer lexer) {
                this.lexer = lexer;
            }

            /**
             * Counts the current token.
             */
            private void count() {
                if (this.lexer.getTokenType() != null) {
                    Editing.this.scanned += this.lexer.getTokenEnd() - this.lexer.getTokenStart();
                }
            }

            @Override
            public void start(@NotNull final CharSequence buffer, final int startOffset, final int endOffset,
                              final int initialState) {
                this.lexer.start(buffer, startOffset, endOffset, initialState);
                this.count();
            }

            @Override
            public void start(@NotNull final CharSequence buffer, final int startOffset, final int endOffset,
                              final int initialState, final TokenIterator tokens) {
                this.start(buffer, startOffset, endOffset, initialState);
            }

            @Override
            public int getStartState() {
                return 0;
            }

            @Override
            public boolean isRestartableState(final int state) {
                final Object counted = this.lexer;
                return counted instanceof final RestartableLexer restartable
                        ? restartable.isRestartableState(state) : state == 0;
            }

            @Override
            public int getState() {
                return this.lexer.getState();
            }

            @Override
            public IElementType getTokenType() {
                return this.lexer.getTokenType();
            }

            @Override
            public int getTokenStart() {
                return this.lexer.getTokenStart();
            }

            @Override
            public int getTokenEnd() {
                return this.lexer.getTokenEnd();
            }

            @Override
            public void advance() {
                this.lexer.advance();
                this.count();
            }

            @Override
            @NotNull
            public CharSequence getBufferSequence() {
                return this.lexer.getBufferSequence();
            }

            @Override
            public int getBufferEnd() {
                return this.lexer.getBufferEnd();
            }
        }
    }

    /**
     * The platform's highlighter, which shows its tokens to the test.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Highlighter extends LexerEditorHighlighter {

        /**
         * Highlights with a lexer and no colours.
         *
         * @param lexer the lexer
         */
        private Highlighter(@NotNull final Lexer lexer) {
            super(new SyntaxHighlighter() {
                @Override
                @NotNull
                public Lexer getHighlightingLexer() {
                    return lexer;
                }

                @Override
                public TextAttributesKey @NotNull [] getTokenHighlights(final IElementType type) {
                    return TextAttributesKey.EMPTY_ARRAY;
                }
            }, (EditorColorsScheme) Proxy.newProxyInstance(EditorColorsScheme.class.getClassLoader(),
                    new Class<?>[]{EditorColorsScheme.class}, (proxy, method, arguments) -> null));
        }

        /**
         * Returns the tokens as the editor has them.
         *
         * @return each token with its range and what is stored for it
         */
        @NotNull
        private List<String> tokens() {
            final SegmentArrayWithData segments = this.getSegments();
            final List<String> tokens = new ArrayList<>(segments.getSegmentCount());
            for (int position = 0; position < segments.getSegmentCount(); position++) {
                tokens.add(segments.unpackTokenFromData(segments.getSegmentData(position)) + " "
                        + segments.getSegmentStart(position) + ".." + segments.getSegmentEnd(position));
            }
            return tokens;
        }
    }
}
