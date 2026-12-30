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

package de.splatgames.aether.xini.intellij.structure;

import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Verifies which parts of a file fold and what stays readable.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniFoldsTest {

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
    @DisplayName("a section keeps its header line")
    void section() {
        assertEquals(List.of("[db] ; main...\n\n[web]\n"), folded("[db] ; main\na = 1\nb = 2\n\n[web]\n"));
    }

    @Test
    @DisplayName("a function, a check, a unit and a script keep what stands before their brace")
    void blocks() {
        assertEquals(List.of("fn f(x: int) -> int {...}\n"), folded("fn f(x: int) -> int {\n x\n}\n"));
        assertEquals(List.of("check c = {...}\n"), folded("check c = {\n true\n}\n"));
        assertEquals(List.of("unit L: int {...}\n"), folded("unit L: int {\n mm = 1\n}\n"));
        assertEquals(List.of("script {...}\n", "script {\n @allow(\"unused\")\n fn f() {...}\n}\n"),
                folded("script {\n @allow(\"unused\")\n fn f() {\n  1\n }\n}\n"));
        assertEquals(List.of("script {...}\n", "script {\nstruct P {...}\nenum E {\nA\n}\nimpl P {\n}\n}\n",
                        "script {\nstruct P {\nx: int\n}\nenum E {...}\nimpl P {\n}\n}\n",
                        "script {\nstruct P {\nx: int\n}\nenum E {\nA\n}\nimpl P {...}\n}\n"),
                folded("script {\nstruct P {\nx: int\n}\nenum E {\nA\n}\nimpl P {\n}\n}\n"));
    }

    @Test
    @DisplayName("the blocks in a function fold as in Java, and so does a match")
    void blocksInFunctions() {
        final String text = """
                fn f() {
                  if a {
                    1
                  } else {
                    2
                  }
                  for x in y {
                    x
                  }
                  while a {
                    1
                  }
                  loop {
                    break;
                  }
                  match x {
                    1 => {
                      2
                    }
                    _ => 3,
                  }
                  let g = |n| {
                    n
                  };
                }
                """;
        assertEquals(List.of("fn f() {...}", "  if a {...}", "  } else {...}", "  for x in y {...}",
                        "  while a {...}", "  loop {...}", "  match x {...}", "    1 => {...}", "  let g = |n| {...}"),
                XiniFolds.of(platform.file("a.xini", text), text).stream()
                        .map((@NotNull final XiniFolds.Fold fold) -> text.substring(
                                text.lastIndexOf('\n', fold.start()) + 1, fold.start()) + fold.placeholder())
                        .toList());
    }

    @Test
    @DisplayName("a value keeps its key and its brackets")
    void values() {
        assertEquals(List.of("a = [...]\n"), folded("a = [\n 1,\n 2\n]\n"));
        assertEquals(List.of("a = {...}\n"), folded("a = {\n b = 1\n}\n"));
        assertEquals(List.of("a = ${...}\n"), folded("a = ${\n 1\n}\n"));
        assertEquals(List.of(), folded("a = [1, 2]\n"));
    }

    @Test
    @DisplayName("each branch folds, the group does not")
    void branches() {
        assertEquals(List.of("#if A...\n#elif B\nb = 1\n#else\nc = 1\n#endif\n",
                        "#if A\na = 1\n#elif B...\n#else\nc = 1\n#endif\n",
                        "#if A\na = 1\n#elif B\nb = 1\n#else...\n#endif\n"),
                folded("#if A\na = 1\n#elif B\nb = 1\n#else\nc = 1\n#endif\n"));
    }

    @Test
    @DisplayName("an elifdef or elifndef branch of version 1.1 folds like an elif")
    void elifdefBranches() {
        assertEquals(List.of("#xini 1.1\n#ifdef A...\n#elifdef B\nb = 1\n#elifndef C\nc = 1\n#endif\n",
                        "#xini 1.1\n#ifdef A\na = 1\n#elifdef B...\n#elifndef C\nc = 1\n#endif\n",
                        "#xini 1.1\n#ifdef A\na = 1\n#elifdef B\nb = 1\n#elifndef C...\n#endif\n"),
                folded("#xini 1.1\n#ifdef A\na = 1\n#elifdef B\nb = 1\n#elifndef C\nc = 1\n#endif\n"));
    }

    @Test
    @DisplayName("a header of more than three lines and a run of includes fold")
    void header() {
        assertEquals(List.of("#xini 1.1\n#include \"a\"...\na = 1\n"),
                folded("#xini 1.1\n#include \"a\"\n#include \"b\"\na = 1\n"));
        assertEquals(List.of("#xini 1.1...\na = 1\n", "#xini 1.1\n#include \"a\"...\na = 1\n"),
                folded("#xini 1.1\n#include \"a\"\n#include \"b\"\n#include \"c\"\na = 1\n"));
        assertEquals(List.of(), folded("#xini 1.1\n#include \"a\"\na = 1\n"));
    }

    @Test
    @DisplayName("a region folds with its own end, unless it crosses something else")
    void regions() {
        assertEquals(List.of("#region x...\n", "#region x\n#region y...\n#endregion\n"),
                folded("#region x\n#region y\na = 1\n#endregion\n#endregion\n"));
        assertEquals(List.of("a = 1\n#region x\n[db]...\n"),
                folded("a = 1\n#region x\n[db]\nb = 1\n#endregion\nc = 1\n"));
        assertEquals(List.of(), folded("#endregion\na = 1\n#region x\nb = 1\n"));
    }

    @Test
    @DisplayName("a file without parts and a broken one fold what can be read")
    void malformed() {
        assertEquals(List.of(), folded(""));
        assertEquals(List.of(), folded("; only\n\n; comments\n"));
        assertEquals(List.of(), folded("[db]\n"));
        assertEquals(List.of("a = [...]\n"), folded("a = [\n1,\n2\n"));
        assertEquals(List.of("fn f() {...}\n"), folded("fn f() {\n1\n"));
        assertEquals(List.of(), XiniFolds.of(platform.file("a.xini", "[db]\na = 1\n"), "[db]\na = 1"));
    }

    @Test
    @DisplayName("a part without its closing bracket ends in front of the next one and covers none of its lines")
    void unclosed() {
        assertEquals(List.of("a = [...]\nb = 3\n"), folded("a = [\n1,\n2\nb = 3\n"));
        // A line that begins like a key is the next key, so nothing is left of the map to fold.
        assertEquals(List.of("a = {\nx = 1\n\n[s]...\n"), folded("a = {\nx = 1\n\n[s]\nb = 3\n"));
        final String one = "  fn f() {\n    1\n";
        final String two = "  fn g() {\n    2\n  }\n";
        final List<String> found = folded("#xini 1.1\nscript {\n" + one + "\n" + two + "}\n");
        assertEquals(List.of("#xini 1.1\nscript {...}\n",
                "#xini 1.1\nscript {\n  fn f() {...}\n\n" + two + "}\n",
                "#xini 1.1\nscript {\n" + one + "\n  fn g() {...}\n}\n"), found);
    }

    @Test
    @DisplayName("a block without its opening brace does not fold, and the blocks in it and behind it do")
    void unopened() {
        final String text = """
                script {
                  fn f() -> int
                    if a {
                      1
                    }
                  }
                  fn g() {
                    2
                  }
                }
                """;
        assertEquals(List.of("script {...}\n",
                        text.replace("{\n      1\n    }", "{...}"),
                        text.replace("{\n    2\n  }", "{...}")),
                folded(text));
    }

    @Test
    @DisplayName("a description of a part has its range and nothing of the file")
    void description() {
        final String text = "pw = [\nhunter2\n]\n";
        assertEquals("[5..16 [...]]", XiniFolds.of(platform.file("a.xini", text), text).toString());
    }

    @Test
    @DisplayName("in all sample files the parts are nested or apart, never equal and never at a comment")
    void ranges() {
        final Set<XiniKind> kinds = EnumSet.noneOf(XiniKind.class);
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final PsiFile file = platform.file(sample.name(), sample.text());
            final ArrayDeque<XiniFolds.Fold> around = new ArrayDeque<>();
            XiniFolds.Fold before = null;
            for (final XiniFolds.Fold fold : XiniFolds.of(file, sample.text())) {
                final String message = sample.path() + ": " + fold;
                assertTrue(0 <= fold.start() && fold.start() < fold.end() && fold.end() <= sample.text().length(),
                        message);
                assertTrue(sample.text().substring(fold.start(), fold.end()).contains("\n"), message);
                assertTrue(before == null || before.start() < fold.start()
                        || before.start() == fold.start() && before.end() > fold.end(), message);
                while (!around.isEmpty() && around.element().end() <= fold.start()) {
                    around.pop();
                }
                assertTrue(around.isEmpty() || fold.end() <= around.element().end(), message);
                assertTrue("\n{[$".indexOf(sample.text().charAt(fold.start())) >= 0, message);
                around.push(fold);
                before = fold;
                kinds.add(XiniNodes.kindOf(fold.element().getNode()));
            }
        }
        assertEquals(EnumSet.of(XiniKind.SECTION, XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH,
                XiniKind.UNIT_DECLARATION, XiniKind.SCRIPT_BLOCK, XiniKind.BLOCK_EXPR, XiniKind.MATCH_EXPR,
                XiniKind.COMPUTED_VALUE, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.IMPL_DECL,
                XiniKind.HEADER, XiniKind.INCLUDE_DIRECTIVE, XiniKind.REGION_DIRECTIVE, XiniKind.LIST_VALUE,
                XiniKind.MAP_VALUE), kinds);
    }

    @Test
    @DisplayName("every declaration with a block in braces on several lines folds in all sample files")
    void nothingLost() {
        int blocks = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final PsiFile file = platform.file(sample.name(), sample.text());
            final List<Integer> starts = new ArrayList<>();
            XiniFolds.of(file, sample.text()).forEach((@NotNull final XiniFolds.Fold fold) -> starts.add(fold.start()));
            final List<ASTNode> open = new ArrayList<>(List.of(file.getNode()));
            while (!open.isEmpty()) {
                final ASTNode node = open.removeLast();
                final XiniKind kind = XiniNodes.kindOf(node);
                if ((kind == XiniKind.BLOCK_EXPR || kind == XiniKind.UNIT_LIST) && node.textContains('\n')
                        && isBlockOfDeclaration(node) && XiniNodes.child(node, XiniKind.L_BRACE) != null) {
                    blocks++;
                    assertTrue(starts.contains(node.getStartOffset()), sample.path() + ":" + node.getStartOffset());
                }
                open.addAll(List.of(node.getChildren(null)));
            }
        }
        assertTrue(blocks > 50, "only " + blocks + " blocks");
    }

    @Test
    @DisplayName("a known file has exactly the folds that its text shows")
    void knownFile() {
        final SampleFiles.Sample sample = SampleFiles.all().stream()
                .filter((@NotNull final SampleFiles.Sample found) -> found.path().replace('\\', '/')
                        .equals("xini-conformance/src/test/resources/brackets/difficulty.xini"))
                .findFirst().orElseThrow();
        final PsiFile file = platform.file(sample.name(), sample.text());
        final List<XiniKind> kinds = new ArrayList<>();
        XiniFolds.of(file, sample.text()).forEach((@NotNull final XiniFolds.Fold fold) ->
                kinds.add(XiniNodes.kindOf(fold.element().getNode())));
        assertEquals(List.of(XiniKind.HEADER, XiniKind.SCRIPT_BLOCK, XiniKind.IMPL_DECL, XiniKind.BLOCK_EXPR,
                XiniKind.MATCH_EXPR, XiniKind.BLOCK_EXPR, XiniKind.MATCH_EXPR, XiniKind.SECTION), kinds);
    }

    @Test
    @DisplayName("deep nesting folds without a deep stack")
    void deep() {
        folded("a = " + "[\n".repeat(5_000));
        folded("#region a\n".repeat(5_000) + "a = 1\n" + "#endregion\n".repeat(5_000));
    }

    @Test
    @DisplayName("twice the keys take about twice the time, and 5,000 lines take less than 30 ms")
    void linear() {
        final long[] best = {Long.MAX_VALUE, Long.MAX_VALUE};
        final String[] texts = {keys(1_000), keys(2_000)};
        final PsiFile[] files = {platform.file("a.xini", texts[0]), platform.file("b.xini", texts[1])};
        for (int round = 0; round < 20; round++) {
            for (int size = 0; size < 2; size++) {
                final long start = System.nanoTime();
                assertEquals(1_000 * (size + 1) * 2, XiniFolds.of(files[size], texts[size]).size());
                best[size] = Math.min(best[size], System.nanoTime() - start);
            }
        }
        assertTrue(best[1] < 4 * best[0], best[0] + " ns became " + best[1] + " ns");
        assertTrue(best[0] < TimeUnit.MILLISECONDS.toNanos(30), best[0] + " ns");
    }

    /**
     * Reports whether a block is that of a function, a check or a unit and not one in an expression.
     *
     * @param block block to look at
     * @return {@code true} for the block of a declaration
     */
    private static boolean isBlockOfDeclaration(@NotNull final ASTNode block) {
        final ASTNode parent = block.getTreeParent();
        final XiniKind kind = XiniNodes.kindOf(parent);
        return kind == XiniKind.UNIT_DECLARATION || kind == XiniKind.FN_DECL || kind == XiniKind.SCRIPT_BODY
                && XiniNodes.kindOf(parent.getTreeParent()) == XiniKind.FN_ITEM;
    }

    /**
     * Writes many sections of five lines.
     *
     * @param count number of sections
     * @return the text
     */
    @NotNull
    private static String keys(final int count) {
        final StringBuilder text = new StringBuilder();
        for (int section = 0; section < count; section++) {
            text.append("[s").append(section).append("]\na = [\n 1,\n 2\n]\n");
        }
        return text.toString();
    }

    /**
     * Folds each part of a text on its own.
     *
     * @param text text of a file
     * @return what stays visible, one text for each part
     */
    @NotNull
    private static List<String> folded(@NotNull final String text) {
        return XiniFolds.of(platform.file("a.xini", text), text).stream()
                .map((@NotNull final XiniFolds.Fold fold) ->
                        text.substring(0, fold.start()) + fold.placeholder() + text.substring(fold.end()))
                .toList();
    }
}
