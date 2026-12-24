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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.psi.TokenType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Presses Backspace in front of every line of files with everything that a line can end with, and expects that a
 * stroke that removes more than one character changes blanks and line ends only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Backspace in front of any line")
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class XiniBackspaceSweepTest extends EditorTest {

    /**
     * File with comments and text blocks in lists, maps, units, sections and scripts.
     */
    @NotNull
    private static final String TEXT = """
            #xini 1.1
            #scripts allow

            ; first
            [db] # main
                host = a
            # low
                port = 1

            [db.list]
            l = [ # one
                1, # two
                2, ; three
                # four
                3 # five
            ]
            m = {
                a = 1, # six
                b = [
                    "x", // seven
                    "y"
                ] # eight
            } # nine
            note = \"""
                hello
                  # no comment
                \"""
            raw = '''
                hello
                '''
            notes = [
                \"""
                a
                \""", # ten
                '''
                b
                '''
            ]

            unit u { # eleven
                base a # twelve
                b = 2 a // thirteen
            }

            script {
                /// Text about it.
                /// More text.
                fn f(
                    a: int, // fourteen
                    b: int
                ) -> int // fifteen
                {
                    let c = a; // sixteen
                    /* seventeen
                       eighteen */
                    let d = \"""
                        x \\{ a } # y
                        \\{
                            b // nineteen
                        }
                        \""";
                    if a > b // twenty
                    {
                        c
                    } else { // twenty-one
                        b
                            .g() // twenty-two
                            .h()
                    }
                }
            }
            v = ${ // twenty-three
                f(1, // twenty-four
                    2)
            }
            #if A
                x = 1
            #endif
            """;

    /**
     * Seed of the choice.
     */
    private static final long SEED = 7;

    @Test
    @DisplayName("joins no code into a comment or a text, and no comment into code")
    void keepsTheTokens() throws IOException {
        this.sweep(TEXT, 1);
    }

    @Test
    @DisplayName("changes no token of a long script")
    void keepsTheTokensOfALongScript() throws IOException {
        try (InputStream file = Objects.requireNonNull(this.getClass().getResourceAsStream("rules.xini"))) {
            this.sweep(new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "")
                    .replace("<caret>", ""), 8);
        }
    }

    /**
     * Presses the key in front of lines, each with the indentation it has, with a deeper one or with none. A seed picks
     * them, always the same ones, because every press takes a while.
     *
     * @param text the file
     * @param step one line of so many is taken
     */
    private void sweep(@NotNull final String text, final int step) {
        final Random random = new Random(SEED);
        final List<String> lines = text.lines().toList();
        final List<String> wrong = new ArrayList<>();
        int jumps = 0;
        this.run(() -> this.ide().configureByText("a.xini", text));
        for (int line = 1; line < lines.size(); line += 1 + random.nextInt(2 * step - 1)) {
            final String code = lines.get(line).stripLeading();
            final String indent = lines.get(line).substring(0, lines.get(line).length() - code.length());
            final String blanks = List.of(indent, indent + "   ", "").get(random.nextInt(3));
            final String before = String.join("\n", lines.subList(0, line)) + "\n" + blanks + code + "\n"
                    + String.join("\n", lines.subList(line + 1, lines.size())) + "\n";
            final int caret = String.join("\n", lines.subList(0, line)).length() + 1 + blanks.length();
            this.run(() -> {
                WriteCommandAction.runWriteCommandAction(this.ide().getProject(),
                        () -> this.editor().getDocument().setText(before));
                this.editor().getCaretModel().moveToOffset(caret);
            });
            final List<String> tokens = this.tokens();
            this.press("\b");
            if (this.text().length() < before.length() - 1) {
                jumps++;
                if (!tokens.equals(this.tokens())) {
                    wrong.add((line + 1) + ": " + this.around());
                }
            }
        }
        assertEquals("", String.join("\n", wrong), wrong.size() + " of " + jumps);
        assertTrue(jumps > 5, () -> "the key joins lines and goes back in the file");
    }

    /**
     * Returns the line with the caret.
     *
     * @return the line
     */
    @NotNull
    private String around() {
        final String shown = this.shown();
        final AtomicInteger offset = new AtomicInteger();
        this.run(() -> offset.set(this.editor().getCaretModel().getOffset()));
        final int caret = offset.get();
        final int end = shown.indexOf('\n', caret);
        return shown.substring(shown.lastIndexOf('\n', caret) + 1, end < 0 ? shown.length() : end);
    }

    /**
     * Returns the tokens of the open file.
     *
     * @return kind and text of each token that is not blank, without the blanks that begin the lines of a text
     */
    @NotNull
    private List<String> tokens() {
        final List<String> found = new ArrayList<>();
        this.run(() -> {
            final HighlighterIterator tokens = this.editor().getHighlighter().createIterator(0);
            final CharSequence text = this.editor().getDocument().getImmutableCharSequence();
            for (; !tokens.atEnd(); tokens.advance()) {
                if (tokens.getTokenType() != TokenType.WHITE_SPACE) {
                    found.add(tokens.getTokenType() + " " + text.subSequence(tokens.getStart(), tokens.getEnd())
                            .toString().replaceAll("\n[ \t]+", "\n"));
                }
            }
        });
        return found;
    }
}
