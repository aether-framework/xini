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

import com.intellij.lang.LanguageFormatting;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleManager;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks where lines within brackets stand: after Enter, after pasting, and in a file that the formatter wrote.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("A line within brackets")
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class XiniLineLayoutTest extends EditorTest {

    /**
     * Longest time in milliseconds that pasting a large script takes; far above what it needs.
     */
    private static final long BOUND = 10_000;

    @ParameterizedTest
    @DisplayName("stands deeper in the middle of a statement and goes back behind its end")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            `k = ${^    let a =|^}`#                `k = ${^    let a =^        |^}`
            `k = ${^    let a = 1 +|^}`#            `k = ${^    let a = 1 +^        |^}`
            `k = ${^    let a =^        1;|^}`#     `k = ${^    let a =^        1;^    |^}`
            `k = ${^    a^        && b +|^}`#       `k = ${^    a^        && b +^        |^}`
            `k = ${^    a^        && b;|^}`#        `k = ${^    a^        && b;^    |^}`
            `k = ${^    a|.b()^}`#                  `k = ${^    a^        |.b()^}`
            `k = ${^    a^        .b()|.c()^}`#     `k = ${^    a^        .b()^        |.c()^}`
            `k = ${^    f(1,|2)^}`#                 `k = ${^    f(1,^        |2)^}`
            `k = ${^    f(1,^        2,|3)^}`#      `k = ${^    f(1,^        2,^        |3)^}`
            `k = ${^    let a = 1;|^}`#             `k = ${^    let a = 1;^    |^}`
            `k = ${^    a|^}`#                      `k = ${^    a^    |^}`
            `k = [^    1,|^]`#                      `k = [^    1,^    |^]`
            `k =|`#                                 `k =^|`
            `k = a,|`#                              `k = a,^|`
            """)
    void afterEnter(final String before, final String after) {
        assertEquals(after.replace('^', '\n'), this.typed(before.replace('^', '\n'), "\n"));
    }

    @ParameterizedTest
    @DisplayName("ends a comment and a string that Enter would leave open")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            `k = ${^    /*|^    a^}`#                       `k = ${^    /*^    |^     */^    a^}`
            `k = ${^    /**|^    a^    /* b */^}`#          `k = ${^    /**^     * |^     */^    a^    /* b */^}`
            `k = ${^    /*|^    */^}`#                      `k = ${^    /*^    |^    */^}`
            `k = ${^    let a = "x|y";^}`#                  `k = ${^    let a = "x" +^        "|y";^}`
            `k = ${^    let a = "x|";^}`#                   `k = ${^    let a = "x" +^        "|";^}`
            `k = ${^    let a = "x"|;^}`#                   `k = ${^    let a = "x"^    |;^}`
            `k = ${^    let a = "x|y".len();^}`#            `k = ${^    let a = ("x" +^        "|y").len();^}`
            `k = ${^    let a = "x\\|n";^}`#                `k = ${^    let a = "x" +^        "|\\n";^}`
            `k = ${^    let a = "x\\{ b }y|z";^}`#          `k = ${^    let a = "x\\{ b }y" +^        "|z";^}`
            `k = ${^    let a = "x|y\\{ b }z";^}`#          `k = ${^    let a = "x" +^        "|y\\{ b }z";^}`
            `k = "x|y"`#                                    `k = "x^|y"`
            """)
    void afterEnterInsideAToken(final String before, final String after) {
        assertEquals(after.replace('^', '\n'), this.typed(before.replace('^', '\n'), "\n"));
    }

    @Test
    @DisplayName("comes from a model that puts XINI into the list of file types that a save formats")
    void listedForSaving() {
        assertNotNull(LanguageFormatting.INSTANCE.forLanguage(XiniPsiLanguage.INSTANCE));
    }

    @ParameterizedTest
    @DisplayName("is completed with its brackets, its block and its end")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            `script {^    fn f|^}`#                      `script {^    fn f() {^        |^    }^}`
            `script {^    pub fn f(a: int|^}`#           `script {^    pub fn f(a: int) {^        |^    }^}`
            `script {^    fn f() -> int|^}`#             `script {^    fn f() -> int {^        |^    }^}`
            `script {^    fn f() = 1|^    fn g() = 1;^}`#  `script {^    fn f() = 1;^    |^    fn g() = 1;^}`
            `script {^    fn f() = 1|^}`#                `script {^    fn f() = 1;^    |^}`
            `script {^    extern fn f(a: int|^}`#        `script {^    extern fn f(a: int);^    |^}`
            `script {^    fn f() { 1 }|^}`#              `script {^    fn f() { 1 }^    |^}`
            `script {^    const A: int = 1|^}`#          `script {^    const A: int = 1;^    |^}`
            `script {^    enum A|^}`#                    `script {^    enum A {^        |^    }^}`
            `script {^    enum A {^        B|^    }^}`#  `script {^    enum A {^        B,^        |^    }^}`
            `k = ${^    if a|^    b^}`#                  `k = ${^    if a {^        |^    }^    b^}`
            `k = ${^    if f(a|^    b^}`#                `k = ${^    if f(a) {^        |^    }^    b^}`
            `k = ${^    if a {^    } else|^}`#           `k = ${^    if a {^    } else {^        |^    }^}`
            `k = ${^    let a = if b|^    c^}`#          `k = ${^    let a = if b {^        |^    }^    c^}`
            `k = ${^    let a = if b { 1 } else { 2 }|^    c^}`#  `k = ${^    let a = if b { 1 } else { 2 };^    |^    c^}`
            `k = ${^    while a > 1| // c^}`#            `k = ${^    while a > 1 {^        |^    } // c^}`
            `k = ${^    let a = f(1, [2|^    b^}`#       `k = ${^    let a = f(1, [2]);^    |^    b^}`
            `k = ${^    l|et a = 1^}`#                   `k = ${^    let a = 1;^    |^}`
            `k = ${^    let a =|^}`#                     `k = ${^    let a =^        |^}`
            `k = ${^    let a = 1;|^}`#                  `k = ${^    let a = 1;^    |^}`
            `k = ${^    f(1|^}`#                         `k = ${^    f(1)^    |^}`
            `k = ${^    f(1)|^    b^}`#                  `k = ${^    f(1);^    |^    b^}`
            `k = ${^    f(|^        1^    )^    b^}`#    `k = ${^    f(^        |^        1^    )^    b^}`
            `k = ${^    match a {^        1 => 2|^    }^}`#  `k = ${^    match a {^        1 => 2,^        |^    }^}`
            `k = ${^    let a =^        1|^    b^}`#     `k = ${^    let a =^        1;^    |^    b^}`
            `k = ${^    g(1,^      2|^    b^}`#          `k = ${^    g(1,^      2);^    |^    b^}`
            `k = 1|`#                                    `k = 1^|`
            `k = [1|]`#                                  `k = [1]^|`
            """)
    void completed(final String before, final String after) {
        final String start = before.replace('^', '\n');
        this.open("a.xini", start);
        this.perform("EditorCompleteStatement");
        assertEquals(after.replace('^', '\n'), this.shown());
        this.undo();
        assertEquals(start.replace("|", ""), this.text());
    }

    @ParameterizedTest
    @DisplayName("has its closing bracket after Enter between the opening one and more text")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            `script {^    fn f() {|a^}`#                 `script {^    fn f() {^        |a^    }^}`
            `script {^    fn f() {|a }^}`#               `script {^    fn f() {^        |a }^}`
            `script {^    fn f() {|a;^        b^    }^}`#  `script {^    fn f() {^        |a;^        b^    }^}`
            `script {^    f(() => {|a)^}`#               `script {^    f(() => {^        |a)^}`
            `k = ${^    f(|1)^}`#                        `k = ${^    f(^        |1)^}`
            """)
    void afterEnterBehindABrace(final String before, final String after) {
        assertEquals(after.replace('^', '\n'), this.typed(before.replace('^', '\n'), "\n"));
    }

    @ParameterizedTest
    @DisplayName("takes its place when a dot begins it, and its end is typed only once")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            .#`k = ${^    a^    |^}`#               `k = ${^    a^        .|^}`
            .#`k = ${^    a|^}`#                    `k = ${^    a.|^}`
            .#`k = 1^|`#                            `k = 1^.|`
            ;#`k = ${^    let a = 1|;^}`#           `k = ${^    let a = 1;|^}`
            ;#`k = ${^    let a = "x|;"^}`#         `k = ${^    let a = "x;|;"^}`
            ;#`|; a`#                               `;|; a`
            """)
    void afterASign(final String sign, final String before, final String after) {
        assertEquals(after.replace('^', '\n'), this.typed(before.replace('^', '\n'), sign));
    }

    @ParameterizedTest
    @DisplayName("takes its place when it is pasted, and one undo takes everything back")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            `k = ${^    |^}`#          `if a {^b;^}`#              `k = ${^    if a {^        b;^    }|^}`
            `k = ${^|^}`#              `if a {^    b;^}^`#         `k = ${^    if a {^        b;^    }^|^}`
            `k = ${^    |^}`#          `        a;^        b;`#    `k = ${^    a;^    b;|^}`
            `k = ${^    |^}`#          `a(1,^2);^b;`#              `k = ${^    a(1,^        2);^    b;|^}`
            `k = [^    |^]`#           `1,^[^2^]`#                 `k = [^    1,^    [^        2^    ]|^]`
            `k = ${^    f(|)^}`#       `1`#                        `k = ${^    f(1|)^}`
            `|`#                       `k = [^  1^]`#              `k = [^  1^]|`
            """)
    void afterPasting(final String before, final String pasted, final String after) {
        final String start = before.replace('^', '\n');
        this.open("a.xini", start);
        this.paste(pasted.replace('^', '\n'));
        assertEquals(after.replace('^', '\n'), this.shown());
        this.undo();
        assertEquals(start, this.shown());
    }

    @Test
    @DisplayName("stands where the formatter put it")
    void agreesWithTheFormatter() throws IOException {
        final String text = this.rules();
        this.open("a.xini", text);
        final List<String> wrong = new ArrayList<>();
        final List<String> lines = text.lines().toList();
        this.run(() -> XiniLineLayout.indents(this.editor(), 0, lines.size()).forEach((line, indent) -> {
            final String code = lines.get(line).stripLeading();
            if (!lines.get(line).equals(indent + code)) {
                wrong.add((line + 1) + ": '" + indent + "' " + lines.get(line - 1) + " / " + lines.get(line));
            }
        }));
        assertEquals("", String.join("\n", wrong), () -> wrong.size() + " lines");
    }

    @Test
    @DisplayName("takes its place in a large paste without a noticeable wait")
    void pastesALargeScript() {
        final StringBuilder pasted = new StringBuilder();
        final StringBuilder expected = new StringBuilder("script {\n");
        for (int index = 0; index < 1250; index++) {
            pasted.append("fn f").append(index).append("() -> int {\nlet a = 1;\na\n}\n");
            expected.append("    fn f").append(index).append("() -> int {\n        let a = 1;\n        a\n    }\n");
        }
        this.open("a.xini", "script {\n|}\n");
        final long begin = System.nanoTime();
        this.paste(pasted.toString());
        final long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        assertEquals(expected + "}\n", this.text());
        assertTrue(took < BOUND, () -> took + " ms");
    }

    @ParameterizedTest
    @DisplayName("takes its place by the actions that only indent, and one undo takes everything back")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            AutoIndentLines#`k = ${^a|;^}^`#                                 `k = ${^    a;^}|^`
            AutoIndentLines#`k = ${^<selection>if a {^b;^}^</selection>}^`#  `k = ${^    if a {^        b;^    }^|}^`
            AutoIndentLines#`k = ${^    let a = 1;^  |b^}^`#                 `k = ${^    let a = 1;^    b^}|^`
            AutoIndentLines#`k = [^<selection>'''</selection>^  a^'''^]^`#   `k = [^    '''|^  a^'''^]^`
            EditorLineEnd#`k = ${^|^}^`#                                     `k = ${^    |^}^`
            EditorLineEnd#`k = ${^    let a =^|^    b^}^`#                   `k = ${^    let a =^        |^    b^}^`
            """)
    void byAnAction(final String action, final String before, final String after) {
        final String start = before.replace('^', '\n').replace("</selection>", "</selection>|");
        this.open("a.xini", start.replace("</selection>|", "|</selection>"));
        this.perform(action);
        assertEquals(after.replace('^', '\n'), this.shown());
        this.undo();
        assertEquals(start.replace("<selection>", "").replace("</selection>", ""), this.shown());
    }

    @ParameterizedTest
    @DisplayName("stays where it is at the level of the entries, in a text and in a comment")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '~', textBlock = """
            AutoIndentLines#`k = 1^  a| = 2^`
            AutoIndentLines#`k = 1^a|^`
            AutoIndentLines#`k = [^    '''^  a|^    '''^]^`
            AutoIndentLines#`k = ${^    /* a^ b|^    */^}^`
            EditorLineEnd#`k = 1^|^b = 2^`
            ReformatCode#`k = ${^a|;^  b^}^`
            """)
    void staysThere(final String action, final String before) {
        final String start = before.replace('^', '\n');
        this.open("a.xini", start);
        this.perform(action);
        assertEquals(start.replace("|", ""), this.text());
    }

    @Test
    @DisplayName("stays where it is in a copy of the file that the platform formats")
    void leavesACopy() {
        this.open("a.xini", "k = ${\na;\n  b\n}\n");
        this.run(() -> {
            final PsiFile copy = (PsiFile) this.ide().getFile().copy();
            WriteCommandAction.runWriteCommandAction(this.ide().getProject(), () -> {
                CodeStyleManager.getInstance(this.ide().getProject()).reformat(copy);
            });
            assertEquals("k = ${\na;\n  b\n}\n", copy.getText());
        });
    }

    @Test
    @DisplayName("takes its place in a large selection without a noticeable wait")
    void indentsALargeScript() {
        final StringBuilder text = new StringBuilder("script {\n");
        final StringBuilder expected = new StringBuilder("script {\n");
        for (int index = 0; index < 1250; index++) {
            text.append("fn f").append(index).append("() -> int {\nlet a = 1;\na\n}\n");
            expected.append("    fn f").append(index).append("() -> int {\n        let a = 1;\n        a\n    }\n");
        }
        this.open("a.xini", text + "}\n");
        this.perform(IdeActions.ACTION_SELECT_ALL);
        final long begin = System.nanoTime();
        this.perform("AutoIndentLines");
        final long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        assertEquals(expected + "}\n", this.text());
        assertTrue(took < BOUND, () -> took + " ms");
    }

    /**
     * Pastes a text at the caret.
     *
     * @param text the text
     */
    private void paste(@NotNull final String text) {
        CopyPasteManager.getInstance().setContents(new StringSelection(text));
        this.perform(IdeActions.ACTION_EDITOR_PASTE);
    }

    /**
     * Reads a long script in the layout of the formatter.
     *
     * @return the text
     * @throws IOException if it is not readable
     */
    @NotNull
    private String rules() throws IOException {
        try (InputStream file = Objects.requireNonNull(this.getClass().getResourceAsStream("rules.xini"))) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "").replace("<caret>", "");
        }
    }
}
