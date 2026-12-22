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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies which comments of a XINI text are documentation and which declaration each belongs to.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniDocCommentsTest {

    @Test
    @DisplayName("joins consecutive lines to one comment, from its first mark to the end of its last line")
    void joinsLines() {
        assertEquals(List.of("/// One.\n    ///\n    /// Two."),
                found("#xini 1\nscript {\n    /// One.\n    ///\n    /// Two.\n    fn f() -> int { 1 }\n}\n"));
    }

    @Test
    @DisplayName("an empty line or an ordinary comment ends a comment")
    void breaksRuns() {
        assertEquals(List.of("/// One.", "/// Two.", "/// Three."),
                found("script {\n/// One.\n\n/// Two.\n// no\n/// Three.\nfn f() { }\n}\n"));
    }

    @Test
    @DisplayName("reads carriage returns, tabs and an end without a line break")
    void readsLineEnds() {
        assertEquals(List.of("/// One.\r\n\t/// Two."),
                found("script {\r\n\t/// One.\r\n\t/// Two.\r\n\tfn f() { }\r\n}\r\n"));
        assertEquals(List.of("/// One.\r/// Two."), found("script {\r/// One.\r/// Two.\rfn f() { }\r}"));
        assertEquals(List.of("/// Last."), found("script {\n/// Last."));
        assertEquals(List.of("///"), found("script {\n///"));
    }

    @Test
    @DisplayName("finds the comments in every kind of script")
    void findsEveryScript() {
        assertEquals(List.of("/// a", "/// b", "/// c", "/// d", "/// e"), found("""
                fn one(x: int) -> int {
                    /// a
                    x
                }
                two = ${
                    /// b
                    2
                } # /// no
                check three = (
                    /// c
                    true)
                list = [1, ${
                    /// d
                    4
                }]
                script
                script {
                    const T = "x\\{
                        /// e
                        5
                    }";
                }
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "script {\n//// four\nfn f() { }\n}\n",
        "script {\n// two\nfn f() { }\n}\n",
        "script {\nfn f() { } /// after code\n}\n",
        "script {\n/* /// in\n/// a /* nested */\n/// block */\nfn f() { }\n}\n",
        "script {\nconst A = \"\"\"\n/// text\n\\\"\"\"\n/// text\n\"\"\";\n}\n",
        "script {\nconst A = '''\n/// text\n''';\n}\n",
        "text = \"\"\"\nscript {\n/// text\n\"\"\"\n",
        "text = '''\nscript {\n/// text\n'''\n",
        "list = [\"script {\", '${',\n/// element\n]\n",
        "/// key = 1\n[a]\n/// other = 2\n",
        "a = script {\n/// x = 1\n",
        "; script {\n/// x = 1\n",
        "[script {]\n/// x = 1\n",
        "script = {\n/// x\n}\n",
        "fn = 1\n/// x\n",
        "check a == 1\n/// x\n",
        "#region script {\n/// x\n",
        "//! not a library\nscript { }\n"})
    @DisplayName("finds nothing in text, in other comments, after code and outside scripts")
    void findsNothing(@NotNull final String text) {
        assertEquals(List.of(), found(text));
    }

    @Test
    @DisplayName("goes on after every construct that could hide the end of a script")
    void staysInStep() {
        final String script = "script {\n/// a\nfn f() { }\n}\n";
        for (final String before : List.of("a = \"x\\\" ${ \"\n", "a = 'x\\'\n", "a = \"open\n", "a = ${ \"}\" }\n",
                "a = ${ '}' }\n", "a = ${ f(\"\\{ \"}\" }\") }\n", "a = ${ /* } */ 1 }\n", "a = { b = { c = 1 } }\n",
                "a = [ # ] \n ]\n", "a: List<int> = [1] # x\n", "unit T: long { t = 1\n u = 2 }\n",
                "pub unit T {\n t = 1\n}\n", "unit T: long = 1\n", "fn f(a: int) -> int = a\n",
                "fn f(a: int,\n b: int) -> int { a }\n", "check c = a == 1\n", "script { # ' \n}\n",
                "script { fn f() { 1 } }\n", "a = ${ 'x\n }\n", "a = \"\"\"\n\\\"\"\"\n\"\"\"\n", "\"k\\\"\" = 1\n")) {
            assertEquals(List.of("/// a"), found(before + script), before);
        }
    }

    @Test
    @DisplayName("reads the comments of the header in a library text and from version 1.1 on, up to the first other line")
    void readsHeader() {
        final String text = "#xini 1.1\n//! One.\n//!\n\n//! Two.\n#module xini.x\nscript {\n//! no\n}\n";

        assertEquals(List.of("//! One.\n//!", "//! Two."), found(text, true));
        assertEquals(List.of("//! One.\n//!", "//! Two."), found(text));
        assertEquals(List.of(), found(text.replace("1.1", "1.0")));
        assertEquals(List.of(), found("[a]\n//! no\n", true));
        assertEquals(List.of(), found("#xini 1.1\n[a]\n//! no = {\n"));
        assertEquals(List.of("/// Key."), found("#xini 1.1\n/// Key.\n//! no\na = 1\n"));
    }

    @Test
    @DisplayName("a file comment that the parser refuses is no comment: behind a doc line or inside a condition")
    void refusesFileComments() {
        assertEquals(List.of("/// K."), found("#xini 1.1\n/// K.\n#module m\n//! no\na = 1\n"));
        assertEquals(List.of(), found("#xini 1.1\n#if X\n//! no\n#endif\na = 1\n"));
        assertEquals(List.of(), found("#xini 1.1\n#ifndef X\n#else\n//! no\n#endif\na = 1\n"));
        assertEquals(List.of("//! yes"), found("#xini 1.1\n#if X\n#endif\n//! yes\na = 1\n"));
        assertEquals(List.of("//! yes"), found("#xini 1.1\n#ifdef X\n#endif\n#module m\n//! yes\na = 1\n"));
    }

    @Test
    @DisplayName("a comment on a script declaration is found in a file of version 1.1")
    void findsScriptComments() {
        assertEquals(List.of("/// F."), found("#xini 1.1\n#scripts allow\nscript {\n/// F.\nfn f() -> int = 1\n}\n"));
    }

    @Test
    @DisplayName("a comment belongs to the declaration behind it, with its attributes and its body")
    void findsOwners() {
        assertEquals(List.of("#[intrinsic]\n    pub type List<K, V>;", "impl<K, V> X {\n        /// Len.\n"
                        + "        fn len(self, a: int) -> int { if a { 1 } else { 2 } }\n    }",
                "fn len(self, a: int) -> int { if a { 1 } else { 2 } }"), owners("""
                script {
                    /// Type.
                    #[intrinsic]
                    pub type List<K, V>;
                    /// Impl.
                    impl<K, V> X {
                        /// Len.
                        fn len(self, a: int) -> int { if a { 1 } else { 2 } }
                    }
                }
                """));
    }

    @Test
    @DisplayName("from version 1.1 on, a comment belongs to the section, key, unit, function or name behind it")
    void findsConfigurationOwners() {
        assertEquals(List.of("secret [server]", "secret port: int = 8080 # x",
                "unit Ticks: long {\n  /// One.\n  t = 1,\n  /// Many.\n  /// More.\n  sec = 20t\n}", "t = 1",
                "sec = 20t", "#define NAME 1", "hosts = [\n  /// no\n  \"a ]\"\n]", "fn f() -> int { 1 }",
                "fn g() -> int = 2", "fn h() { }"), owners("""
                #xini 1.1
                /// Section.
                secret [server]
                /// Key.
                  ; between
                  secret port: int = 8080 # x \s
                /// Unit.
                unit Ticks: long {
                  /// One.
                  t = 1,
                  /// Many.
                  /// More.
                  sec = 20t
                }
                /// Define.
                #define NAME 1
                /// List.
                hosts = [
                  /// no
                  "a ]"
                ] ; rest
                /// Function.
                fn f() -> int { 1 }
                /// Line.
                fn g() -> int = 2
                script {
                  /// In a script.
                  fn h() { }
                }
                """, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\na = 1", " \t\na = 1", "#include \"b.xini\"\na = 1", "#if X\na = 1\n#endif",
        "#module m", "script { }", "script {\nfn f() { }\n}", "", "/// Second.\n\nb = 1"})
    @DisplayName("a blank line, a directive, a script and the end of the file take no comment")
    void findsNoConfigurationOwner(@NotNull final String rest) {
        assertEquals(List.of("-"), owners("#xini 1.1\n/// Lost.\n" + rest, false));
        assertEquals(List.of("-"), owners(("#xini 1.1\n/// Lost.\n" + rest).replace("\n", "\r\n"), false));
    }

    @Test
    @DisplayName("an ordinary comment that looks like a directive does not separate a comment from its key")
    void readsPlainComments() {
        assertEquals(List.of("a = 1"), owners("#xini 1.1\n/// A.\n#includes\n# text\na = 1", false));
        assertEquals(List.of("-", "b = 2"), owners("#xini 1.1\nunit T {\n/// Lost.\n\na = 1,\n/// B.\nb = 2 }",
                false));
    }

    @ParameterizedTest
    @CsvSource({"#xini 1.1, 1", "#xini\\t2 , 1", "#xini 1.10, 1", "#!/bin/x\\n#xini 1.1, 1", "\uFEFF#xini 1.1, 1",
        "#xini 1, 0", "#xini 1.0, 0", "#xini, 0", "#xini 1.1 x, 0", "#xini 1.01, 0", "#xini 0.9, 0", "#xini(1.1), 0",
        "; x\\n#xini 1.1, 0", "#xini 1.1.1, 0"})
    @DisplayName("the first line decides whether the configuration has documentation comments")
    void readsVersion(@NotNull final String marker, final int count) {
        final String start = marker.replace("\\n", "\n").replace("\\t", "\t");

        assertEquals(count, found(start + "\n/// A.\na = 1\n").size());
        assertEquals(0, found(start + "\n/// A.\na = 1\n", true).size());
    }

    @Test
    @DisplayName("a comment belongs to a field or a variant without the comma behind it")
    void findsFieldOwners() {
        assertEquals(List.of("a: Map<int, int>", "b: int"),
                owners("script {\nstruct S {\n/// A.\na: Map<int, int>,\n/// B.\nb: int\n}\n}\n"));
    }

    @Test
    @DisplayName("a comment with nothing behind it and a header comment belong to nothing")
    void findsNoOwner() {
        assertEquals(List.of("-", "-"), owners("//! Head.\nscript {\nfn f() { }\n/// Lost.\n}\n"));
        assertEquals(List.of("-"), owners("script {\n/// Last."));
        assertEquals(List.of("fn f("), owners("script {\n/// Open.\nfn f("));
    }

    @Test
    @DisplayName("a library text states since when it and its declarations are stable")
    void findsVersions() {
        final String text = """
                #xini 1.1
                //! File.
                #![stable(version = "1.0")]
                script {
                    /// New.
                    #[intrinsic]
                    #[stable( version="1.1" )]
                    fn f();
                    /// Old.
                    fn g() { }
                    #[stable(version = "1.2")]
                    fn h();
                    /// Other.
                    #[unstable(version = "1.3")]
                    fn i();
                }
                """;

        assertEquals(Arrays.asList("1.0", "1.1", null, null), XiniDocComments.scan(text, true, null, () -> { }).stream()
                .map(XiniDocComments.Comment::since).toList());
        assertEquals(Arrays.asList(null, null, null, null), XiniDocComments.scan(text, false, null, () -> { }).stream()
                .map(XiniDocComments.Comment::since).toList());
        assertEquals(Arrays.asList(null, null, null), XiniDocComments.scan(text.replace("#xini 1.1", "#xini 1"), false,
                null, () -> { }).stream()
                .map(XiniDocComments.Comment::since).toList());
    }

    @Test
    @DisplayName("the comment of a file takes the version of its module, a declaration does not")
    void inheritsTheVersionOfTheModule() {
        final String plain = "#xini 1\n//! File.\nscript {\n  /// Function.\n  fn f();\n}\n";
        final String own = "#xini 1\n#![stable(version = \"1.4\")]\n//! File.\n";

        assertEquals(Arrays.asList("1.0", null), XiniDocComments.scan(plain, true, "1.0", () -> { }).stream()
                .map(XiniDocComments.Comment::since).toList());
        assertEquals(List.of("1.4"), XiniDocComments.scan(own, true, "1.0", () -> { }).stream()
                .map(XiniDocComments.Comment::since).toList());
    }

    @Test
    @DisplayName("the version of a module is read from its header only")
    void readsTheVersionOfAModule() {
        assertEquals("1.0", XiniDocComments.version("#xini 1\n\n#![stable(version = \"1.0\")]\n//! File.\n"));
        assertNull(XiniDocComments.version("#xini 1\n//! File.\nscript {\n#![stable(version = \"1.0\")]\n}\n"));
        assertNull(XiniDocComments.version("a = 1\n#![stable(version = \"1.0\")]\n"));
        assertNull(XiniDocComments.version(""));
    }

    @Test
    @DisplayName("every beginning of a text is read without an exception, and the comments stay inside it")
    void readsEveryBeginning() {
        final String text = "\uFEFF#xini 1\n//! H\nunit T: long { t = 1 }\na = \"\\\"\" \nb = [${ 1 }, '''x''']\nscript {\n"
                + "  /// A \uD83D\uDE00\n  #[x(\"y\")]\n  fn f(a: int) -> string { \"\\{ f(1) } \\\\\" /* /* */ */ }\n"
                + "  const B = \"\"\"\n \\{ 1 } \"\"\";\n}\ncheck c = 1 < 2\n";
        checkBeginnings(text, true);
        checkBeginnings("#xini 1.1\n//! H\n/// D\n#define A 1\n/// U\nunit T: long {\n/// t\n t = 1,\n/// s\n s = 2t }\n"
                + "/// K\nk = [\n/// no\n{ a = \"\\\"\" } ]\n/// F\nfn f() = ${\n/// v\n1 }\n/// S\n[s] \n/// E", false);
    }

    /**
     * Reads every beginning of a text and checks the ranges of what is found.
     *
     * @param text complete text
     * @param library whether the text is read by the rules of the library
     */
    private static void checkBeginnings(@NotNull final String text, final boolean library) {
        for (int end = 0; end <= text.length(); end++) {
            final int length = end;
            for (final XiniDocComments.Comment comment : XiniDocComments.scan(text.substring(0, end), library, null,
                    () -> { })) {
                assertTrue(comment.start() < comment.end() && comment.end() <= length, comment.toString());
                assertTrue(comment.ownerStart() < 0 || comment.end() < comment.ownerStart()
                        && comment.ownerStart() < comment.ownerEnd() && comment.ownerEnd() <= length,
                        length + " " + comment);
            }
        }
    }

    @Test
    @DisplayName("an indented comment of the header is a comment of the header, and its attribute is read")
    void readsIndentedHeader() {
        assertEquals(List.of("//! One.\n \t//! Two."), found("#xini 1\n \t//! One.\n \t//! Two.\nscript { }\n", true));
        final String text = "#xini 1\n\t//! File.\n \t#![stable(version = \"1.4\")]\n//! More.\n";
        assertEquals("1.4", XiniDocComments.scan(text, true, null, () -> { }).getFirst().since());
    }

    @Test
    @DisplayName("an attribute with a number sign and an exclamation mark ends at its bracket in a script")
    void endsReservedAttribute() {
        assertEquals(List.of(), found("script {\n  #![a] }\n/// Doc.\nfn g() { }\n", true));
        assertEquals(List.of(), found("script {\n  #![a(\"]\")] }\n/// Doc.\nfn g() { }\n", true));
    }

    @Test
    @DisplayName("looks for cancellation once per line, also inside a long block")
    void checksEveryLine() {
        final String lines = "x\n".repeat(100);
        for (final String block : List.of("/*\n" + lines + "*/", "a = \"\"\"\n" + lines + "\"\"\"",
                "a = '''\n" + lines + "'''")) {
            final int[] calls = {0};
            XiniDocComments.scan("script {\n" + block + "\n}\n", false, null, () -> calls[0]++);
            assertTrue(calls[0] >= 100, block.substring(0, 3) + " " + calls[0]);
        }
    }

    @Test
    @DisplayName("a long text can be cancelled")
    void canBeCancelled() {
        final String text = "script {\n" + "fn f() { 1 }\n".repeat(1000) + "}\n";

        assertThrows(CancellationException.class, () -> XiniDocComments.scan(text, false, null, () -> {
            throw new CancellationException();
        }));
    }

    @Test
    @DisplayName("a text is XINI by its ending or by its first line")
    void knowsTheLevel() {
        assertTrue(XiniDocComments.isXini("[a]\n", "xini"));
        assertTrue(XiniDocComments.isXini("", "XINI"));
        assertTrue(XiniDocComments.isXini("#xini 1\n", "ini"));
        assertTrue(XiniDocComments.isXini("#xini", null));
        assertTrue(XiniDocComments.isXini("\uFEFF#!/bin/x\r\n#xini 1\n", "ini"));
        assertFalse(XiniDocComments.isXini("script {\n", "ini"));
        assertFalse(XiniDocComments.isXini("#xini = 1\n", "ini"));
        assertFalse(XiniDocComments.isXini("#xinix\n", "ini"));
        assertFalse(XiniDocComments.isXini("\n#xini 1\n", "ini"));
        assertFalse(XiniDocComments.isXini("#!/bin/x", null));
    }

    /**
     * Returns the comments of an ordinary file.
     *
     * @param text complete text
     * @return the text of each comment
     */
    @NotNull
    private static List<String> found(@NotNull final String text) {
        return found(text, false);
    }

    /**
     * Returns the comments of a text.
     *
     * @param text complete text
     * @param library whether the text is read by the rules of the library
     * @return the text of each comment
     */
    @NotNull
    private static List<String> found(@NotNull final String text, final boolean library) {
        return XiniDocComments.scan(text, library, null, () -> { }).stream()
                .map(comment -> text.substring(comment.start(), comment.end())).toList();
    }

    /**
     * Returns what the comments of a library text belong to.
     *
     * @param text complete text
     * @return the text of each declaration, {@code -} for none
     */
    @NotNull
    private static List<String> owners(@NotNull final String text) {
        return owners(text, true);
    }

    /**
     * Returns what the comments of a text belong to.
     *
     * @param text complete text
     * @param library whether the text is read by the rules of the library
     * @return the text of each declaration, {@code -} for none
     */
    @NotNull
    private static List<String> owners(@NotNull final String text, final boolean library) {
        return XiniDocComments.scan(text, library, null, () -> { }).stream().map(comment -> comment.ownerStart() < 0 ? "-"
                : text.substring(comment.ownerStart(), comment.ownerEnd())).toList();
    }
}
