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


package de.splatgames.aether.xini.intellij.moving;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Moves lines of all sample files and verifies that the files keep their meaning.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 4, unit = TimeUnit.MINUTES)
class XiniMovePropertyTest {

    /**
     * Largest number of lines that are tried in one file.
     */
    private static final int LINES = 30;

    /**
     * Number of groups the files are split into, so that each group ends within its own time limit.
     */
    private static final int BATCHES = 8;

    /**
     * Files with what the files of the repository seldom have: modifiers on headers, blank lines between comments and
     * what they belong to, attributes and values over several lines.
     */
    @NotNull
    private static final @Unmodifiable List<SampleFiles.Sample> MADE = List.of(
            made("headers.xini", """
                    #xini 1.1

                    [a]
                    x = 1

                    [b]
                    z = 1

                    /// About d.
                    open [d]
                    y = 2

                    ; About e.
                    final [e]
                    w = 3
                    # About f.
                    open final [f]
                    v = 4
                    #if DEV
                    open [g]
                    u = 5
                    #endif
                    """),
            made("blanks.xini", """
                    #xini 1.1
                    #include "other.xini"

                    //! About the file.

                    ; free

                    /// About port.
                    port = 8080

                    host = "a"
                    ; touches nothing

                    t = \"""
                      x

                      y
                      \"""

                    list = [
                      1,

                      2
                    ]

                    #define DEV

                    /* block

                       comment */
                    [s]

                    k = 1
                    """),
            made("attributes.xini", """
                    #xini 1.1

                    script {
                        /// One.
                        @deprecated("x")
                        fn one() -> int {
                            let a = 1;

                            a
                        }

                        // About two.
                        @deprecated("y")
                        fn two() -> int { 2 }
                    }

                    @deprecated("k")
                    key = 1
                    other = 2
                    """));

    /**
     * The platform with the parser of XINI.
     */
    private static PlatformProject platform;

    @BeforeAll
    static void start() {
        platform = new PlatformProject();
    }

    @AfterAll
    static void stop() {
        platform.close();
    }

    @ParameterizedTest(name = "batch {0}")
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7})
    @DisplayName("a move keeps every key in its section with its value, adds no error and can be taken back")
    void meaning(final int batch) {
        final List<SampleFiles.Sample> samples = new ArrayList<>(SampleFiles.all());
        samples.addAll(MADE);
        final Tally tally = new Tally();
        for (int index = batch; index < samples.size(); index += BATCHES) {
            final SampleFiles.Sample sample = samples.get(index);
            check(sample, MADE.contains(sample) ? Integer.MAX_VALUE : LINES, tally);
        }

        assertEquals(List.of(), tally.wrong.subList(0, Math.min(40, tally.wrong.size())),
                tally.wrong.size() + " of " + tally.moves);
        final String count = tally.moves + " moves, " + tally.back + " taken back, " + tally.several + " with two";
        assertTrue(tally.moves > 300 && tally.back > 300 && tally.several > 20, count);
    }

    @Test
    @DisplayName("without one closing bracket, what moves still leaves every key and its value whole")
    void missingBracket() {
        final Random random = new Random(20_261_224);
        final Tally tally = new Tally();
        final List<SampleFiles.Sample> samples = SampleFiles.all();
        int files = 0;
        for (int index = 0; index < samples.size(); index += 4) {
            final SampleFiles.Sample sample = samples.get(index);
            final List<Integer> closing = IntStream.range(0, sample.text().length())
                    .filter((final int offset) -> "]})".indexOf(sample.text().charAt(offset)) >= 0).boxed().toList();
            if (closing.isEmpty() || errors(sample, sample.text()) > 0) {
                continue;
            }
            final int gone = closing.get(random.nextInt(closing.size()));
            final SampleFiles.Sample broken = new SampleFiles.Sample(sample.path() + " without " + gone,
                    sample.name(), new StringBuilder(sample.text()).deleteCharAt(gone).toString(), sample.library());
            files++;
            check(broken, LINES, tally);
        }

        assertEquals(List.of(), tally.wrong.subList(0, Math.min(40, tally.wrong.size())),
                tally.wrong.size() + " of " + tally.moves);
        assertTrue(files > 100 && tally.moves > 300, files + " files, " + tally.moves + " moves");
    }

    /**
     * Tries the moves of one file.
     *
     * @param sample the file
     * @param lines largest number of lines to try
     * @param tally receives what went wrong and what was done
     */
    private static void check(@NotNull final SampleFiles.Sample sample, final int lines, @NotNull final Tally tally) {
        final String text = sample.text();
        final PsiFile file = platform.file(sample.name(), text);
        final Data before = data(sample, file, text);
        final List<Integer> starts = lineStarts(text);
        final int step = Math.max(1, (starts.size() - 1) / lines + 1);
        for (int line = 0; line < starts.size(); line += step) {
            for (final boolean down : new boolean[]{true, false}) {
                checkOne(sample, file, before, line, down, tally);
                for (final int other : new int[]{line + 1, line + 3}) {
                    if (other < starts.size()) {
                        checkTwo(sample, file, before, List.of(starts.get(line), starts.get(other)), down, tally);
                    }
                }
            }
        }
    }

    /**
     * Tries one move with one caret.
     *
     * @param sample the file
     * @param file its tree
     * @param before what it means
     * @param line line of the caret
     * @param down direction
     * @param tally receives what went wrong and what was done
     */
    private static void checkOne(@NotNull final SampleFiles.Sample sample, @NotNull final PsiFile file,
                                 @NotNull final Data before, final int line, final boolean down,
                                 @NotNull final Tally tally) {
        final String text = sample.text();
        final int caret = lineStarts(text).get(line);
        final XiniMove.Plan plan = XiniMove.plan(file, text, List.of(TextRange.from(caret, 0)), down);
        final String place = sample.path() + ":" + (line + 1) + (down ? " down" : " up");
        final List<String> rows = List.of(text.split("\n", -1));
        final boolean blank = rows.get(line).isBlank();
        final int other = down ? line + 1 : line - 1;
        // The editor reads the library texts as its user's files and sees errors there.
        final SampleFiles.Sample opened =
                new SampleFiles.Sample(sample.path(), sample.name(), sample.text(), false);
        if (plan instanceof XiniMove.Lines && errors(opened, text) == 0 && other >= 0 && other < rows.size()) {
            // The platform swaps the line with the one beside it.
            final List<String> swapped = new ArrayList<>(rows);
            Collections.swap(swapped, line, other);
            final String moved = String.join("\n", swapped);
            final Data now = data(opened, platform.file(sample.name(), moved), moved);
            if (!now.keys().equals(before.keys()) || now.errors() > 0) {
                tally.wrong.add(place + " changes the file as a line move");
            }
        }
        if (!(plan instanceof final XiniMove.Swap swap)) {
            return;
        }
        tally.moves++;
        final String moved = Moves.apply(text, swap);
        final PsiFile after = platform.file(sample.name(), moved);
        final Data now = data(sample, after, moved);
        if (!now.keys().equals(before.keys()) || now.errors() > before.errors()) {
            tally.wrong.add(place + " changes the file");
            return;
        }
        if (blank && !now.comments().equals(before.comments())) {
            tally.wrong.add(place + " moves a blank line between a comment and what it belongs to");
            return;
        }
        if (blank || isComment(sample, swap.first(), swap.firstEnd())
                || isComment(sample, swap.second(), swap.secondEnd())) {
            return;
        }
        tally.back++;
        final int again = lineStarts(moved).get(Moves.newLine(swap));
        if (!(XiniMove.plan(after, moved, List.of(TextRange.from(again, 0)), !down)
                instanceof final XiniMove.Swap second) || !Moves.apply(moved, second).equals(text)) {
            tally.wrong.add(place + " cannot be taken back");
        }
    }

    /**
     * Tries one move with two carets.
     *
     * @param sample the file
     * @param file its tree
     * @param before what it means
     * @param carets the offsets of the carets
     * @param down direction
     * @param tally receives what went wrong and what was done
     */
    private static void checkTwo(@NotNull final SampleFiles.Sample sample, @NotNull final PsiFile file,
                                 @NotNull final Data before, @NotNull final List<Integer> carets, final boolean down,
                                 @NotNull final Tally tally) {
        final String text = sample.text();
        final List<TextRange> ranges = carets.stream()
                .map((@NotNull final Integer caret) -> TextRange.from(caret, 0)).toList();
        if (!(XiniMove.plan(file, text, ranges, down) instanceof final XiniMove.Swap swap)) {
            return;
        }
        tally.several++;
        final String moved = Moves.apply(text, swap);
        final Data now = data(sample, platform.file(sample.name(), moved), moved);
        final List<Integer> rows = carets.stream()
                .map((@NotNull final Integer caret) -> lineStarts(text).indexOf(caret)).toList();
        final boolean moves = rows.stream()
                .allMatch((@NotNull final Integer row) -> row >= swap.first() && row < swap.firstEnd());
        if (!moves || !now.keys().equals(before.keys()) || now.errors() > before.errors()) {
            tally.wrong.add(sample.path() + ":" + rows + (down ? " down" : " up")
                    + (moves ? " changes the file" : " leaves a caret behind"));
        }
    }

    /**
     * Makes a file that is not in the repository.
     *
     * @param name name of the file
     * @param text its text
     * @return the file
     */
    @NotNull
    private static SampleFiles.Sample made(@NotNull final String name, @NotNull final String text) {
        return new SampleFiles.Sample(name, name, text, false);
    }

    @Test
    @DisplayName("a comment that touches a key after the move belongs to it from then on")
    void touchingComment() {
        final String text = "; note\n\na = 1\nb = 2\n";
        final PsiFile file = platform.file("a.xini", text);
        final String moved = Moves.apply(text,
                (XiniMove.Swap) XiniMove.plan(file, text, List.of(TextRange.from(0, 0)), true));

        assertEquals("a = 1\n\n; note\nb = 2\n", moved);
        assertEquals(new XiniMove.Swap(2, 4, 0, 1),
                XiniMove.plan(platform.file("a.xini", moved), moved, List.of(TextRange.from(7, 0)), false));
    }

    /**
     * Reads what a file means as data.
     *
     * @param sample file the text belongs to
     * @param file tree of the text
     * @param text the text
     * @return its keys, the number of its errors and the comments of its declarations
     */
    @NotNull
    private static Data data(@NotNull final SampleFiles.Sample sample, @NotNull final PsiFile file,
                             @NotNull final String text) {
        final List<String> keys = new ArrayList<>();
        final List<String> comments = new ArrayList<>();
        final List<ASTNode> open = new ArrayList<>(List.of(file.getNode()));
        while (!open.isEmpty()) {
            final ASTNode node = open.removeLast();
            final XiniKind kind = XiniNodes.kindOf(node);
            if (kind != null && XiniNodes.DECLARATIONS.contains(kind)) {
                final int from = XiniComments.first(node, false).getStartOffset();
                comments.add(node.getText().lines().findFirst().orElse("") + " <- "
                        + text.substring(from, node.getStartOffset()).replaceAll("\\s+", " "));
            }
            if (kind == XiniKind.ENTRY) {
                final StringBuilder place = new StringBuilder(node.getText());
                for (ASTNode around = node.getTreeParent(); around != null; around = around.getTreeParent()) {
                    final XiniKind outer = XiniNodes.kindOf(around);
                    if (outer == XiniKind.SECTION) {
                        place.insert(0, XiniNodes.child(around, XiniKind.SECTION_HEADER).getText() + " / ");
                    } else if (outer == XiniKind.IF_BRANCH || outer == XiniKind.ELIF_BRANCH
                            || outer == XiniKind.ELSE_BRANCH) {
                        place.insert(0, around.getFirstChildNode().getText() + " / ");
                    }
                }
                keys.add(place.toString());
            }
            for (ASTNode child = node.getFirstChildNode(); child != null; child = child.getTreeNext()) {
                open.add(child);
            }
        }
        Collections.sort(keys);
        Collections.sort(comments);
        return new Data(List.copyOf(keys), errors(sample, text), List.copyOf(comments));
    }

    /**
     * Counts the errors the parser reports.
     *
     * @param sample file the text belongs to
     * @param text the text
     * @return the number
     */
    private static int errors(@NotNull final SampleFiles.Sample sample, @NotNull final String text) {
        final SourceText source = SourceText.of(sample.name(), text);
        final LevelDetection detection = XiniLanguage.detectLevel(source, null, source.name());
        final XiniLanguage language = sample.library() ? XiniLanguage.library()
                : detection.level() == XiniLevel.INI ? XiniLanguage.ini()
                : XiniLanguage.xini(XiniParseOptions.defaults()
                        .withScriptStructure(ScriptStructure.STRUCTURED).forVersion(detection));
        return (int) language.parse(SourceUnit.standalone(source)).diagnostics().stream()
                .filter((@NotNull final Diagnostic found) -> found.severity() == Severity.ERROR)
                .count();
    }

    /**
     * Returns the offsets at which the lines of a text start.
     *
     * @param text text of a file
     * @return the offsets
     */
    @NotNull
    private static @Unmodifiable List<Integer> lineStarts(@NotNull final String text) {
        final List<Integer> starts = new ArrayList<>(List.of(0));
        for (int at = text.indexOf('\n'); at >= 0; at = text.indexOf('\n', at + 1)) {
            starts.add(at + 1);
        }
        return List.copyOf(starts);
    }

    /**
     * Reports whether lines hold comments only.
     *
     * @param sample file with the lines
     * @param first first line
     * @param end line behind the last one
     * @return {@code true} when each line begins like a comment; a directive is one in an INI file only
     */
    private static boolean isComment(@NotNull final SampleFiles.Sample sample, final int first, final int end) {
        final String hash = sample.name().endsWith(".ini") ? "#" : "#(?![a-z])";
        return List.of(sample.text().split("\n", -1)).subList(first, end).stream()
                .allMatch((@NotNull final String line) ->
                        line.isBlank() || line.strip().matches("(;|//|/\\*|" + hash + ").*"));
    }

    /**
     * What a file means as data.
     *
     * @param keys keys with their values, sections and conditions, sorted
     * @param errors number of errors the parser reports
     * @param comments the first line of each declaration with the comments that belong to it, sorted
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Data(@NotNull @Unmodifiable List<String> keys, int errors,
                        @NotNull @Unmodifiable List<String> comments) {
    }

    /**
     * What the moves of a group of files have shown.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Tally {

        /**
         * What went wrong.
         */
        @NotNull
        private final List<String> wrong = new ArrayList<>();

        /**
         * Number of moves with one caret.
         */
        private int moves;

        /**
         * Number of moves that were taken back.
         */
        private int back;

        /**
         * Number of moves with two carets.
         */
        private int several;
    }
}
