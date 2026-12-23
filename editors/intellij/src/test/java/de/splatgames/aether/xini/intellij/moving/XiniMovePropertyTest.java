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
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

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

    @Test
    @DisplayName("a move keeps every key in its section with its value, adds no error and can be taken back")
    void meaning() {
        final List<String> wrong = new ArrayList<>();
        int moves = 0;
        int back = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final String text = sample.text();
            final PsiFile file = platform.file(sample.name(), text);
            final Data before = data(file);
            final List<Integer> starts = lineStarts(text);
            final int step = Math.max(1, (starts.size() + LINES - 1) / LINES);
            for (int line = 0; line < starts.size(); line += step) {
                for (final boolean down : new boolean[]{true, false}) {
                    final int caret = starts.get(line);
                    if (!(XiniMove.plan(file, text, caret, caret, down) instanceof final XiniMove.Swap swap)) {
                        continue;
                    }
                    moves++;
                    final String place = sample.path() + ":" + (line + 1) + (down ? " down" : " up");
                    final String moved = Moves.apply(text, swap);
                    final PsiFile after = platform.file(sample.name(), moved);
                    final Data now = data(after);
                    if (!now.keys().equals(before.keys()) || now.errors() > before.errors()) {
                        wrong.add(place + " changes the file");
                        continue;
                    }
                    if (isComment(sample, swap.first(), swap.firstEnd())
                            || isComment(sample, swap.second(), swap.secondEnd())) {
                        continue;
                    }
                    back++;
                    final int again = lineStarts(moved).get(Moves.newLine(swap));
                    if (!(XiniMove.plan(after, moved, again, again, !down) instanceof final XiniMove.Swap second)
                            || !Moves.apply(moved, second).equals(text)) {
                        wrong.add(place + " cannot be taken back");
                    }
                }
            }
        }

        assertEquals(List.of(), wrong.subList(0, Math.min(40, wrong.size())), wrong.size() + " of " + moves);
        final String count = moves + " moves, " + back + " taken back";
        assertTrue(moves > 3_000 && back > 3_000, count);
    }

    @Test
    @DisplayName("a comment that touches a key after the move belongs to it from then on")
    void touchingComment() {
        final String text = "; note\n\na = 1\nb = 2\n";
        final PsiFile file = platform.file("a.xini", text);
        final String moved = Moves.apply(text, (XiniMove.Swap) XiniMove.plan(file, text, 0, 0, true));

        assertEquals("a = 1\n\n; note\nb = 2\n", moved);
        assertEquals(new XiniMove.Swap(2, 4, 0, 1),
                XiniMove.plan(platform.file("a.xini", moved), moved, 7, 7, false));
    }

    /**
     * Reads what a file means as data.
     *
     * @param file file to read
     * @return its keys and the number of its errors
     */
    @NotNull
    private static Data data(@NotNull final PsiFile file) {
        final List<String> keys = new ArrayList<>();
        int errors = 0;
        final List<ASTNode> open = new ArrayList<>(List.of(file.getNode()));
        while (!open.isEmpty()) {
            final ASTNode node = open.removeLast();
            final XiniKind kind = XiniNodes.kindOf(node);
            if (kind == XiniKind.ERROR) {
                errors++;
            } else if (kind == XiniKind.ENTRY) {
                final StringBuilder place = new StringBuilder(node.getText());
                for (ASTNode around = node.getTreeParent(); around != null; around = around.getTreeParent()) {
                    final XiniKind outer = XiniNodes.kindOf(around);
                    if (outer == XiniKind.SECTION || outer == XiniKind.IF_BRANCH || outer == XiniKind.ELIF_BRANCH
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
        return new Data(List.copyOf(keys), errors);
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
     * @param errors number of places the parser could not read
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Data(@NotNull @Unmodifiable List<String> keys, int errors) {
    }
}
