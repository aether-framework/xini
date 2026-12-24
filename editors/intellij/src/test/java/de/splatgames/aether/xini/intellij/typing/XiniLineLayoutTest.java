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

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate;
import com.intellij.lang.LanguageFormatting;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleManager;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
            `k = ${^    f("x|y", 1);^}`#                    `k = ${^    f("x" +^        "|y", 1);^}`
            `k = ${^    match a {^        "x|y" => 1,^    }^}`#  `k = ${^    match a {^        "x^        |y" => 1,^    }^}`
            `script {^    use "x|y";^}`#                    `script {^    use "x^    |y";^}`
            `k = ${^    let a: "x|y" = 1;^}`#               `k = ${^    let a: "x^    |y" = 1;^}`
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
            `k = ${^    let a = [^        1,^        2|^    ];^}`#  `k = ${^    let a = [^        1,^        2^        |^    ];^}`
            `k = ${^    f(^        1|^    );^}`#         `k = ${^    f(^        1^        |^    );^}`
            `k = ${^    f(^        1|^        // c^        , 2);^}`#  `k = ${^    f(^        1^        |^        // c^        , 2);^}`
            `k = ${^    f(^        1|^        , {a = 2});^}`#  `k = ${^    f(^        1^        |^        , {a = 2});^}`
            `k = ${^    f(^        a|^        b(2)^    );^}`#  `k = ${^    f(^        a^        |^        b(2)^    );^}`
            `k = ${^    f(^        g(1|^    );^}`#       `k = ${^    f(^        g(1)^        |^    );^}`
            `script {^    const A: list<int> = [^        1|^    ];^}`#  `script {^    const A: list<int> = [^        1^        |^    ];^}`
            `script {^    fn f(^        a: int|^    ) { 1 }^}`#  `script {^    fn f(^        a: int^        |^    ) { 1 }^}`
            `k = ${^    if a &&^        b|^    {^        c^    }^}`#  `k = ${^    if a &&^        b^        |^    {^        c^    }^}`
            `k = ${^    if a &&^        b|^    c^}`#     `k = ${^    if a &&^        b {^        |^    }^    c^}`
            `k = ${^    let a = b|^        .c();^}`#     `k = ${^    let a = b^    |^        .c();^}`
            `k = ${^    let a = b|^        + c;^}`#      `k = ${^    let a = b^    |^        + c;^}`
            `k = ${^    let a = b|^        - c;^}`#      `k = ${^    let a = b^    |^        - c;^}`
            `k = ${^    let a = b|^        < c;^}`#      `k = ${^    let a = b^    |^        < c;^}`
            `k = ${^    let a|^        = c;^}`#          `k = ${^    let a^    |^        = c;^}`
            `k = ${^    let a = "x|^}`#                  `k = ${^    let a = "x^    |^}`
            `k = ${^    let a = 'x|^}`#                  `k = ${^    let a = 'x^    |^}`
            `k = ${^    let a = "|^}`#                   `k = ${^    let a = "^    |^}`
            `k = ${^    let a = "x"|^    b^}`#           `k = ${^    let a = "x";^    |^    b^}`
            `k = ${^    let a = ""|^    b^}`#            `k = ${^    let a = "";^    |^    b^}`
            `k = ${^    let a = g()|^        ?;^}`#  `k = ${^    let a = g()^    |^        ?;^}`
            `k = ${^    let a = g()|^    ?;^}`#  `k = ${^    let a = g()^    |^    ?;^}`
            `k = ${^    let a = b|^        [0];^}`#  `k = ${^    let a = b^    |^        [0];^}`
            `k = ${^    let a = b|^        (0);^}`#  `k = ${^    let a = b^    |^        (0);^}`
            `k = ${^    let a = b|^    [0]^}`#  `k = ${^    let a = b;^    |^    [0]^}`
            `k = ${^    let a = b|^    (0)^}`#  `k = ${^    let a = b;^    |^    (0)^}`
            `k = ${^    let a = "x \\{ b }|^}`#  `k = ${^    let a = "x \\{ b }^    |^}`
            `k = ${^    let a = "x \\{ b|^}`#  `k = ${^    let a = "x \\{ b^    |^}`
            `k = ${^    let a = "x \\{ f(b|^}`#  `k = ${^    let a = "x \\{ f(b^    |^}`
            `k = ${^    let a = "x \\{ b }"|^    c^}`#  `k = ${^    let a = "x \\{ b }";^    |^    c^}`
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
    @DisplayName("is split within a string only where an expression stands")
    @ValueSource(strings = {
            "script {^    const A: string = \"x|y\";^}",
            "k = ${^    [a: \"x|y\"]^}",
            "k = ${^    [\"x|y\": 1]^}",
            "k = ${^    [\"a\": 1, \"x|y\": 1]^}",
            "k = ${^    P { a: \"x|y\" }^}",
            "k = ${^    P { b, a: \"x|y\" }^}",
            "k = ${^    match a {^        1 => \"x|y\",^        \"z\" => 2,^    }^}",
            "k = ${^    match a {^        1 => f(\"x|y\"),^        \"z\" => 2,^    }^}",
            "k = ${^    match a {^        n if n == \"x|y\" => 1,^    }^}",
            "k = ${^    match a {^        n if f(\"x|y\") => 1,^    }^}",
            "k = ${^    match f(\"x|y\") {^        1 => 2,^    }^}",
            "k = ${^    if a == \"x|y\" { 1 } else { 2 }^}",
            "k = ${^    if a { \"x|y\" }^    if b { c }^}",
            "k = ${^    b[\"x|y\"] = 1;^}",
            "k = ${^    for a in f(\"x|y\") { a }^}",
            "k = ${^    return \"x|y\";^}",
            "k = ${^    f(a, \"x|y\")^}",
            "k = ${^    (\"x|y\", 1)^}",
            "k = ${^    let a = b || \"x|y\" == c;^}",
            "k = ${^    let (a, b) = (\"x|y\", 1);^}"
    })
    void splitsAnExpression(final String text) {
        assertEquals(text.replace('^', '\n').replace("x|y", "x\" + \"|y").replaceAll("\\s+", " "),
                this.enterWithinXy(text));
    }

    @ParameterizedTest
    @DisplayName("is not split within a string where no operator may stand")
    @ValueSource(strings = {
            "k = ${^    match a {^        1 => 2,^        \"x|y\" => 1,^    }^}",
            "k = ${^    match a {^        1 => { 2 }^        \"x|y\" => 1,^    }^}",
            "k = ${^    match a {^        \"z\" | \"x|y\" => 1,^    }^}",
            "k = ${^    match a {^        \"x|y\" | \"z\" => 1,^    }^}",
            "k = ${^    match a {^        \"x|y\" if b => 1,^    }^}",
            "k = ${^    match a {^        Some(\"x|y\") => 1,^    }^}",
            "k = ${^    match a {^        (\"x|y\", b) => 1,^    }^}",
            "k = ${^    match a {^        P { a: \"x|y\", b } => 1,^    }^}",
            "k = ${^    match a {^        [\"z\", \"x|y\"] if b => 1,^    }^}",
            "k = ${^    if let Some(\"x|y\") = a { 1 }^}",
            "k = ${^    let (\"x|y\", b) = c;^}",
            "k = ${^    for (\"x|y\", b) in c { b }^}",
            "script {^    fn f(a: \"x|y\") -> int { 1 }^}",
            "script {^    fn f(a: int) -> \"x|y\" { 1 }^}",
            "script {^    const A: \"x|y\" = 1;^}",
            "script {^    struct P { a: \"x|y\" }^}",
            "script {^    enum E { A { a: \"x|y\" } }^}",
            "script {^    @allow(\"x|y\")^    fn f() { 1 }^}",
            "script {^    extern env(\"x|y\");^}",
            "script {^    extern env(\"z\", \"x|y\");^}",
            "k = ${^    a.\"x|y\"^}",
            "k = ${^    let (a, b): \"x|y\" = c;^}"
    })
    void splitsNothingElse(final String text) {
        assertEquals(text.replace('^', '\n').replace("x|y", "x |y").replaceAll("\\s+", " "), this.enterWithinXy(text));
    }

    @Test
    @DisplayName("looks at the place of a string without reading the whole file again")
    void readsNothingAgain() {
        this.open("a.xini", "k = ${\n    match a {\n        \"x|y\" => 1,\n    }\n}");
        final Document document = this.editor().getDocument();
        final PsiFile file = this.ide().getFile();
        final PsiDocumentManager documents = PsiDocumentManager.getInstance(this.ide().getProject());
        this.run(() -> WriteCommandAction.runWriteCommandAction(this.ide().getProject(), () -> {
            document.insertString(document.getTextLength(), "\n");
            assertEquals(EnterHandlerDelegate.Result.Continue, new XiniEnterInString().preprocessEnter(file,
                    this.editor(), new Ref<>(this.editor().getCaretModel().getOffset()), new Ref<>(0),
                    DataContext.EMPTY_CONTEXT, null));
            assertTrue(documents.isUncommited(document), "the file was read again");
        }));
    }

    /**
     * Presses Enter between the letters of a string {@code "xy"}. The bar in it marks the caret, and every other bar is
     * a part of the text.
     *
     * @param text text of the file, with a circumflex for each line end
     * @return the text after the key with a mark at the caret and one blank for all blanks between two words
     */
    @NotNull
    private String enterWithinXy(@NotNull final String text) {
        this.run(() -> this.ide().configureByText("a.xini", text.replace('^', '\n').replace("x|y", "x<caret>y")));
        this.press("\n");
        return this.shown().replaceAll("\\s+", " ");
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
            AutoIndentLines#`[a]^k = [1^  other|=2^`
            AutoIndentLines#`[a]^k = [1^  other|=2^    [b]^`
            AutoIndentLines#`[a]^k = [^    2|^  other=2^ third=3^`
            AutoIndentLines#`[a]^k = {b = 1^  other| = 2^`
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

    @ParameterizedTest
    @DisplayName("is found with about as many steps for each line of a long statement")
    @ValueSource(strings = {"a +\n", "+ a\n", "a(\n1) +\n"})
    void readsALongStatementOnce(final String line) {
        this.open("a.xini", "k = ${\n" + line.repeat(4000) + "}\n");
        final AtomicLong steps = new AtomicLong();
        this.run(() -> {
            final Editor counted = counting(Editor.class, this.editor(), steps);
            assertTrue(XiniLineLayout.indents(counted, 0, 8001).size() >= 4000);
        });
        assertTrue(steps.get() > 8000 && steps.get() < 400_000, () -> steps + " steps");
    }

    /**
     * Counts the steps that the tokens of an editor are moved.
     *
     * @param type type of the object
     * @param real the object itself
     * @param steps takes the number of steps
     * @param <T> type of the object
     * @return an object that hands everything on
     */
    @NotNull
    private static <T> T counting(@NotNull final Class<T> type, @NotNull final Object real,
                                  @NotNull final AtomicLong steps) {
        return type.cast(Proxy.newProxyInstance(XiniLineLayoutTest.class.getClassLoader(), new Class<?>[]{type},
                (self, method, arguments) -> {
                    if (method.getName().equals("advance") || method.getName().equals("retreat")) {
                        steps.incrementAndGet();
                    }
                    final Object result = method.invoke(real, arguments);
                    return switch (method.getName()) {
                        case "getHighlighter" -> counting(EditorHighlighter.class, result, steps);
                        case "createIterator" -> counting(HighlighterIterator.class, result, steps);
                        default -> result;
                    };
                }));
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
