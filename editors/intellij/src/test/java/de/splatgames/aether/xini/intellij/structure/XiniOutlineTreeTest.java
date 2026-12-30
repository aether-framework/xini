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

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Verifies which declarations of a file stand in its outline, and below which other one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniOutlineTreeTest {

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
    @DisplayName("sections, keys, functions, units and everything in a script are listed in the order of the file")
    void declarations() {
        assertEquals(List.of("first",
                "db.pool", " url", " size",
                " limit(x: int, y: List<int>)",
                " few",
                " Len", "  mm", "  cm",
                " script",
                "  double(a: int)",
                "  P", "   x", "   y",
                "  E", "   A", "   B", "   C", "    z",
                "  P", "   m(self, k: int)",
                "  N", "  T", "  g(x: int)", "  clock",
                "web",
                "db.pool", " late"), outline("""
                #xini 1.1
                first = 0
                [db.pool]
                url = "x"
                size = [
                  1, 2
                ]
                fn limit(x: int, y: List<int>) -> int { x }
                check few = size <= 10
                unit Len: int { mm = 1, cm = 10 }
                script {
                  @allow("unused")
                  pub fn double(a: int) -> int { a * 2 }
                  struct P { x: int, y: int }
                  enum E { A, B(int), C { z: int } }
                  impl P { fn m(self, k: int) -> int { let q = 1; q } }
                  const N: int = 3;
                  type T = int;
                  extern fn g(x: int) -> int;
                  extern clock;
                }
                [web]
                [db.pool]
                late = 1
                """));
    }

    @Test
    @DisplayName("a declaration in an elifdef or elifndef branch carries its directive")
    void elifdefBranches() {
        assertEquals(List.of("url (#elifdef TEST)", "url (#elifndef DEV)"), outline("""
                #xini 1.1
                #ifdef DEV
                #elifdef TEST
                url = 1
                #elifndef DEV
                url = 2
                #endif
                """));
    }

    @Test
    @DisplayName("branches are no level of their own, and a declaration in one carries its directive")
    void branches() {
        assertEquals(List.of("url (#if DEV)", "url (#elif TEST)", "url (#else)", "db", " a (#if DEV)",
                " b (#if DEV \u203a #if X && Y)", " c"), outline("""
                #if DEV
                url = 1
                #elif TEST
                url = 2
                #else
                url = 3
                #endif
                [db]
                #if DEV
                a = 1
                #if X && Y
                b = 2
                #endif
                #endif
                c = 3
                """));
    }

    @Test
    @DisplayName("a function inside a function is listed below it")
    void functionsInFunctions() {
        assertEquals(List.of("outer()", " inner(a: int)", "  deepest()", "script", " o()", "  i()"), outline("""
                fn outer() {
                  fn inner(a: int) -> int {
                    if a > 0 {
                      fn deepest() { 1 }
                    }
                    a
                  }
                  inner(1)
                }
                script {
                  pub fn o() {
                    fn i() { 1 }
                  }
                }
                """));
    }

    @Test
    @DisplayName("regions, directives, statements and text that cannot be read are not listed")
    void notListed() {
        assertEquals(List.of("a", "script", " f()"), outline("""
                #xini 1.1
                #include "x.xini"
                #region net
                a = ${ let q = 1; q }
                #endregion
                script {
                  fn f() { let x = 1; x }
                  what is this
                }
                """));
    }

    @Test
    @DisplayName("a file without declarations and a broken one have the outline of what can be read")
    void malformed() {
        assertEquals(List.of(), outline(""));
        assertEquals(List.of(), outline("; only\n\n; comments\n"));
        assertEquals(List.of("[]", " a"), outline("[]\na = 1\n"));
        assertEquals(List.of("db", " list"), outline("[db]\nlist = [\n1,\n2\n"));
        assertEquals(List.of("db", " script", "  f(a: int)"), outline("[db]\nscript {\nfn f(a: int) {\n1\n"));
        assertEquals(List.of("a", "b"), outline("a = 1\n= 2\nb = 3\n"));
    }

    @Test
    @DisplayName("every section, key, function, check and unit of all sample files is listed")
    void nothingLost() {
        int count = 0;
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final List<String> expected = new ArrayList<>();
            named(sample.parse(), expected);
            final List<String> actual = new ArrayList<>();
            listed(platform.file(sample.name(), sample.text()), actual);

            assertEquals(expected, actual, sample.path());
            count += expected.size();
        }
        assertTrue(count > 5_000, "only " + count + " declarations");
    }

    @Test
    @DisplayName("exactly the listed elements count as declarations, so the view can mark each of them")
    void declarationsAreListed() {
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final PsiFile file = platform.file(sample.name(), sample.text());
            final List<PsiElement> listed = new ArrayList<>();
            final List<PsiElement> open = new ArrayList<>(List.of(file));
            while (!open.isEmpty()) {
                final List<PsiElement> children = XiniOutlineTree.children(open.removeLast());
                listed.addAll(children);
                open.addAll(children);
            }
            int declarations = 0;
            open.add(file);
            while (!open.isEmpty()) {
                PsiElement child = open.removeLast().getFirstChild();
                while (child != null) {
                    declarations += XiniOutlineTree.isDeclaration(child) ? 1 : 0;
                    open.add(child);
                    child = child.getNextSibling();
                }
            }

            assertTrue(listed.stream().allMatch(XiniOutlineTree::isDeclaration), sample.path());
            assertEquals(listed.size(), declarations, sample.path());
        }
    }

    @Test
    @DisplayName("deep nesting is read without a deep stack")
    void deep() {
        final String text = "a = " + "[".repeat(5_000) + "\nb = 1\n";
        assertEquals("a", outline(text).getFirst());
        assertTrue(outline("#if A\n".repeat(5_000) + "a = 1\n").size() <= 1);
    }

    @Test
    @DisplayName("twice the keys take about twice the time")
    void linear() {
        final long[] best = {Long.MAX_VALUE, Long.MAX_VALUE};
        final PsiFile[] files = {platform.file("a.xini", keys(5_000)), platform.file("b.xini", keys(10_000))};
        for (int round = 0; round < 15; round++) {
            for (int size = 0; size < 2; size++) {
                final long start = System.nanoTime();
                assertEquals(5_000 * (size + 1), Outlines.of(files[size]).size() - 1);
                best[size] = Math.min(best[size], System.nanoTime() - start);
            }
        }
        assertTrue(best[1] < 4 * best[0], best[0] + " ns became " + best[1] + " ns");
    }

    /**
     * Writes a section with many keys.
     *
     * @param count number of keys
     * @return the text
     */
    @NotNull
    private static String keys(final int count) {
        final StringBuilder text = new StringBuilder("[big]\n");
        for (int key = 0; key < count; key++) {
            text.append("key").append(key).append(" = ").append(key).append('\n');
        }
        return text.toString();
    }

    /**
     * Reads the outline of a text.
     *
     * @param text text of a file
     * @return its outline as {@link Outlines#of(PsiElement)} writes it
     */
    @NotNull
    private static List<String> outline(@NotNull final String text) {
        return Outlines.of(platform.file("a.xini", text));
    }

    /**
     * Collects the names of the declarations that the language server lists as well.
     *
     * @param element file or declaration
     * @param names receives the names
     */
    private static void listed(@NotNull final PsiElement element, @NotNull final List<String> names) {
        for (final PsiElement child : XiniOutlineTree.children(element)) {
            final String name = XiniOutlineNames.of(child);
            assertTrue(name != null && !name.isBlank() && name.indexOf('\n') < 0, "a name on one line");
            final boolean function = XiniNodes.kindOf(child.getNode()) == XiniKind.FN_ITEM;
            names.add(function ? name.replaceFirst("\\(.*\\)$", "") : name);
            if (!"script".equals(name)) {
                listed(child, names);
            }
        }
    }

    /**
     * Collects the names of the declarations of a parsed text with the views of the parser.
     *
     * @param node node to look at
     * @param names receives the names
     */
    private static void named(@NotNull final SyntaxNode node, @NotNull final List<String> names) {
        final XiniKind kind = XiniKind.of(node.kind());
        if (kind == XiniKind.SCRIPT_BLOCK) {
            names.add("script");
            return;
        }
        final String name = kind == null ? null : switch (kind) {
            case SECTION -> {
                final SectionView view = new SectionView(node);
                final String path = view.path() == null ? text(view.nameToken()) : view.path().syntax().text();
                yield path == null || path.isBlank() ? "[]" : path;
            }
            case ENTRY -> {
                final EntryView view = new EntryView(node);
                yield view.keyPath() == null ? text(view.keyToken()) : view.keyPath().syntax().text();
            }
            case FN_ITEM -> new FunctionItemView(node).name();
            case CHECK_ITEM -> new CheckItemView(node).name();
            case UNIT_DECLARATION -> new UnitDeclarationView(node).name();
            case UNIT_ENTRY -> new UnitEntryView(node).name();
            default -> null;
        };
        if (name != null && !name.isBlank()) {
            names.add(name.strip().replaceAll("\\s+", " "));
        }
        if (kind != XiniKind.ENTRY && kind != XiniKind.FN_ITEM && kind != XiniKind.CHECK_ITEM
                && kind != XiniKind.ERROR) {
            for (final SyntaxNode child : node.children()) {
                named(child, names);
            }
        }
    }

    /**
     * Returns the text of a token.
     *
     * @param token token, or {@code null}
     * @return its text, or {@code null} without a token
     */
    @Nullable
    private static String text(@Nullable final SyntaxToken token) {
        return token == null ? null : token.text();
    }
}
