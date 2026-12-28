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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins which names of a document are marked when the caret is on one of them.
 *
 * <p>A fixture marks the expected occurrences in its own text: {@code <w:name>} is a write, {@code <r:name>} a read.
 * The marks are removed before the document is opened, and every marked name is tried as the caret position.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniDocumentHighlightsTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Header of a file that runs scripts.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Start of a document that includes the module under test.
     */
    private static final String USES = "#xini 1\n#include \"lib.xini\"\n#scripts allow\n";

    /**
     * Verifies a key with its plain and path reads and a key of the same name in another section.
     */
    @Test
    @DisplayName("a key is marked where it is assigned and where self and root read it")
    void keys() {
        verify(HEAD + "[s]\n<w:y>: int = 1\nz: int = ${ self.<r:y> + root.s.<r:y> }\n"
                + "[t]\ny: int = 2\nq: int = ${ self.y }\n");
        verify(HEAD + "[s]\ny: int = 1\nz: int = ${ self.y + root.s.y }\n"
                + "[t]\n<w:y>: int = 2\nq: int = ${ self.<r:y> }\n");
        verify("#xini 1\n<w:a> = 1\n<w:a> = 2\n");
    }

    /**
     * Verifies a key that a string interpolates.
     */
    @Test
    @DisplayName("a key read inside an interpolation is marked")
    void interpolatedKey() {
        verify(HEAD + "<w:host> = local\nurl: string = ${ \"http://\\{self.<r:host>}/\" }\n");
    }

    /**
     * Verifies a section with its header and its reads.
     */
    @Test
    @DisplayName("a section is marked in its header and where a script reads it")
    void sections() {
        verify(HEAD + "[<w:s>]\na: int = 1\n[<w:s>]\nb: int = 2\n[t]\nn: int = ${ len(root.<r:s>) }\n");
        verify(HEAD + "[<w:s.deep>]\na: int = 1\n[t]\nn: int = ${ len(root.s.<r:deep>) }\n");
    }

    /**
     * Verifies a key that a function assigns, with {@code =} and with a compound assignment.
     */
    @Test
    @DisplayName("an assignment in a function writes the key")
    void assignedKey() {
        verify(HEAD + "[s]\n<w:count>: int = 0\n"
                + "mut fn reset(n: int) { self.<w:count> = 0; self.<w:count> += n; }\n"
                + "twice: int = ${ self.<r:count> * 2 }\n");
    }

    /**
     * Verifies quantity types and units in declarations, annotations and literals.
     */
    @Test
    @DisplayName("quantity types and units are marked at their declaration and their uses")
    void quantitiesAndUnits() {
        verify("#xini 1\nunit <w:Ticks> { t = 1, sec = 20t }\n"
                + "a: <r:Ticks> = 5sec\nb: <r:Ticks> = 1sec\n");
        verify("#xini 1\nunit Ticks { t = 1, <w:sec> = 20t, hour = 60<r:sec> }\n"
                + "a: Ticks = 5<r:sec>\nb: Ticks = 1<r:sec>\n");
        verify(HEAD + "unit <w:Ticks> { t = 1, sec = 20t }\n"
                + "a: <r:Ticks> = ${ let k: <r:Ticks> = 2sec; k }\n");
    }

    /**
     * Verifies script items: a function, a constant, a struct and an enum with a variant.
     */
    @Test
    @DisplayName("script items and enum variants are marked at their declaration and their uses")
    void items() {
        verify(HEAD + "script {\n    fn <w:twice>(n: int) -> int { n * 2 }\n"
                + "    fn four(n: int) -> int { <r:twice>(<r:twice>(n)) }\n}\na: int = ${ <r:twice>(2) }\n");
        verify(HEAD + "script {\n    const <w:LIMIT>: int = 3;\n}\na: int = ${ <r:LIMIT> + <r:LIMIT> }\n");
        verify(HEAD + "script {\n    struct <w:P> { x: int }\n"
                + "    fn make() -> <r:P> { <r:P> { x: 1 } }\n    fn read(p: <r:P>) -> int { p.x }\n}\n");
        verify(HEAD + "script {\n    enum Mode { <w:Fast>, Slow }\n"
                + "    fn f(m: Mode) -> int { match m { Mode::<r:Fast> => 1, Mode::Slow => 2 } }\n"
                + "    fn g() -> Mode { Mode::<r:Fast> }\n}\n");
    }

    /**
     * Verifies that parameters of two functions with the same name are two names.
     */
    @Test
    @DisplayName("a parameter is marked in its own function only")
    void parameters() {
        verify(HEAD + "script {\n    fn f(<w:n>: int, m: int) -> int { <r:n> * <r:n> + m }\n"
                + "    fn g(n: int) -> int { n }\n}\n");
        verify(HEAD + "script {\n    fn f(n: int, m: int) -> int { n * n + m }\n"
                + "    fn g(<w:n>: int) -> int { <r:n> }\n}\n");
        verify(HEAD + "[s]\nfn f(<w:n>: int) -> int { <r:n> + 1 }\nfn g(n: int) -> int { n }\n");
        verify(HEAD + "script {\n    struct P { x: int }\n    impl P {\n"
                + "        fn plus(self, <w:n>: int) -> int { self.x + <r:n> }\n    }\n}\n");
    }

    /**
     * Verifies that a local that shadows another is a name of its own, and that assignments write.
     */
    @Test
    @DisplayName("a shadowing local is a name of its own and assignments write")
    void locals() {
        verify(HEAD + "a: int = ${ let <w:x> = 1; let x = <r:x> + 1; x * x }\n");
        verify(HEAD + "a: int = ${ let x = 1; let <w:x> = x + 1; <r:x> * <r:x> }\n");
        verify(HEAD + "a: int = ${ let mut <w:x> = 1; <w:x> = 2; <w:x> += 3; <r:x> }\n");
        verify(HEAD + "a: string = ${ let <w:x> = 1; \"\\{<r:x>} and \\{<r:x>}\" }\n"
                + "b: int = ${ let x = 1; x }\n");
    }

    /**
     * Verifies the variable of a loop and the parameter of a closure.
     */
    @Test
    @DisplayName("loop variables and closure parameters are marked in their scope")
    void loopsAndClosures() {
        verify(HEAD + "a: int = ${ let mut t = 0; for <w:i> in 0..3 { t += <r:i>; } for i in 0..2 { t += i; } t }\n");
        verify(HEAD + "a: int = ${ let mut t = 0; for i in 0..3 { t += i; } for <w:i> in 0..2 { t += <r:i>; } t }\n");
        verify(HEAD + "a: int = ${ let mut t = 0; for <w:e> in [1, 2] { t += <r:e>; } t }\n");
        verify(HEAD + "a: List<int> = ${ let x = 2; [1, 2].map(|<w:x>| <r:x> + 1) }\n");
        verify(HEAD + "a: List<int> = ${ let <w:k> = 2; [1, 2].map(|x| x + <r:k>) }\n");
    }

    /**
     * Verifies bindings of struct, variant and alternative patterns.
     */
    @Test
    @DisplayName("pattern bindings are marked in their arm")
    void patterns() {
        verify(HEAD + "script {\n    enum E { A(int), B(int), C }\n"
                + "    fn f(e: E) -> int { match e { E::A(<w:v>) => <r:v> + <r:v>, E::B(v) => v, E::C => 0 } }\n}\n");
        verify(HEAD + "script {\n    enum E { A(int), B(int), C }\n"
                + "    fn f(e: E) -> int { match e { E::A(<w:v>) | E::B(<w:v>) => <r:v>, E::C => 0 } }\n}\n");
        verify(HEAD + "script {\n    struct P { x: int, y: int }\n"
                + "    fn sum(p: P) -> int { let P { <w:x>, y } = p; <r:x> + y }\n"
                + "    fn deep(p: P) -> int { match p { P { x: q, .. } => q } }\n}\n");
        verify(HEAD + "script {\n    struct P { x: int, y: int }\n"
                + "    fn deep(p: P) -> int { match p { P { x: <w:q>, .. } => <r:q> } }\n}\n");
    }

    /**
     * Verifies that the reads and declarations of an included file stay out of the answer.
     */
    @Test
    @DisplayName("only the document of the caret is searched")
    void onlyTheDocument() {
        final String text = "#xini 1\n#include \"b.xini\"\n#scripts allow\n<w:k>: int = 1\nm: int = ${ self.<r:k> }\n";
        final MapFileLoader disk = new MapFileLoader()
                .put("file:///w/b.xini", "#xini 1\n#scripts allow\n; far longer than the document that includes it\n"
                        + "k: int = 5\nother: int = ${ self.k + self.k + self.k }\n");
        final Fixture fixture = Fixture.of(text);
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, fixture.text(), XiniLanguageFeatures.create(), disk)) {
            open.overlay("file:///w/c.xini", "#xini 1\n#include \"a.xini\"\n#scripts allow\nc: int = ${ self.k }\n");
            assertThat(marks(open, fixture.carets().getFirst())).isEqualTo(fixture.marks());
        }
    }

    /**
     * Verifies that nothing but a name is marked.
     */
    @Test
    @DisplayName("keywords, literals, comments, the marker, self and root mark nothing")
    void nothingElse() {
        final String text = HEAD + "; note about port\n[s]\nport: int = 8080\nname = port\non = true\n"
                + "n: int = ${ let x = 12; if x > 3 { root.s.port } else { self.port } }\n";
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            for (final String at : List.of("xini 1", "scripts allow", "allow", "note about", "port\n[s]", "8080",
                    "port\non", "true", "let x", "12;", "if x", "else", "root.s", "self.port", "3 {")) {
                assertThat(marks(open, text.indexOf(at) + 1)).as(at).isEmpty();
            }
            assertThat(marks(open, text.length())).isEmpty();
            final int key = text.indexOf("port: int");
            final int first = text.indexOf("port }");
            final int second = text.indexOf("port } }");
            assertThat(marks(open, key)).containsExactly(key + "-" + (key + 4) + " WRITE",
                    first + "-" + (first + 4) + " READ", second + "-" + (second + 4) + " READ");
        }
    }

    /**
     * Verifies that an inactive branch neither answers nor contributes marks.
     */
    @Test
    @DisplayName("an inactive branch has no marks")
    void inactiveBranch() {
        final String text = HEAD + "#if false\nk: int = 1\nscript { fn f(p: int) -> int { p } }\n"
                + "m: int = ${ self.k }\n#else\n<w:k>: int = 2\nn: int = ${ self.<r:k> }\n#endif\n";
        verify(text);
        final String plain = Fixture.of(text).text();
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, plain)) {
            for (int offset = plain.indexOf("k: int = 1"); offset < plain.indexOf("#else"); offset++) {
                assertThat(marks(open, offset)).as("offset %d", offset).isEmpty();
            }
        }
    }

    /**
     * Verifies that a syntax error silences the names of its own entry and no other.
     */
    @Test
    @DisplayName("a half-typed entry has no marks and the rest of the file keeps its marks")
    void brokenEntry() {
        verify(HEAD + "<w:k>: int = 1\nm: int = ${ self.k + ) }\nn: int = ${ self.<r:k> }\n");
        verify(HEAD + "<w:k>: int = 1\nn: int = ${ self.<r:k> }\nm: int = ${ self.k + \n");
        verify("#xini 1\nv = \"open\n<w:k> = 1\n<w:k> = 2\n");
        verify("#xini 1\n<w:k> = 1\nk 2\n<w:k> = 3\n");
        verify("#xini 1\n#if false\nj = \"open\n#endif\n<w:k>: int = 1\n");
        silent(HEAD + "k: int = 1\n", "m: int = ${ self.k + ) }\n", "n: int = ${ self.k }\n");
        silent("#xini 1\nk = 1\n", "v = \"open\n", "w = 1\n");
    }

    /**
     * Verifies that a broken function silences itself, not the functions around it, however its error surfaces.
     */
    @Test
    @DisplayName("a half-typed script item has no marks and the items around it keep theirs")
    void brokenItem() {
        final String good = "    fn one(<w:n>: int) -> int { <r:n> + 1 }\n";
        final String other = "    fn one(n: int) -> int { n + 1 }\n";
        for (final String broken : List.of("    fn bad(n: int) -> int { n + ) }\n",
                "    fn bad(n: int) -> int { let = n; n }\n", "    fn bad(n: int -> int { n }\n")) {
            verify(HEAD + "script {\n" + good + broken + "}\n");
            verify(HEAD + "script {\n" + broken + "    const A: int = 1;\n" + good + "}\n");
            silent(HEAD + "script {\n" + other, broken, "}\nk = 1\n");
        }
        verify(HEAD + "script {\n    fn <w:one>(n: int) -> int { n }\n    fn bad() -> int { one( }\n}\n"
                + "a: int = ${ <r:one>(2) }\n");
    }

    /**
     * Verifies that keys whose section is uncertain are never taken for keys of another section.
     */
    @Test
    @DisplayName("a half-typed section header silences its section, not the others")
    void brokenHeader() {
        for (final String header : List.of("[b", "[", "[]", "[b..c]", "[a", "[a] x")) {
            verify(HEAD + "[a]\n<w:k>: int = 1\nm: int = ${ self.<r:k> }\n" + header + "\nk: int = 2\n"
                    + "[c]\nn: int = ${ root.a.<r:k> }\n");
            silent(HEAD + "[a]\nk: int = 1\n", header + "\nk: int = 2\nm: int = ${ self.k }\n", "[c]\nk: int = 3\n");
        }
    }

    /**
     * Verifies that the keys behind a conditional group that opens a section are not taken for keys of the section in
     * front of the group.
     */
    @Test
    @DisplayName("keys in an undetermined section have no marks")
    void undeterminedSection() {
        final String group = "#if true\n[b]\nx: int = 1\n#endif\n";
        verify(HEAD + "[a]\n<w:k>: int = 1\n" + group + "j: int = 1\nk: int = 2\n[c]\n"
                + "n: int = ${ root.a.<r:k> }\n");
        silent(HEAD + "[a]\nk: int = 1\n" + group, "j: int = 1\nk: int = 2\n", "[c]\nk: int = 3\n");
    }

    /**
     * Verifies that a secret key is marked by name like any other key, and that no text value is.
     */
    @Test
    @DisplayName("a secret key is marked by its name")
    void secretKey() {
        final String text = HEAD + "secret <w:token>: string = token\nplain = token\n";
        verify(text);
        final String plain = Fixture.of(text).text();
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, plain)) {
            assertThat(marks(open, plain.indexOf("token\nplain") + 2)).isEmpty();
        }
    }

    /**
     * Verifies the symbols of the preprocessor in the header, in conditions of every form and in untaken branches.
     */
    @Test
    @DisplayName("a preprocessor symbol is marked where it is defined, removed and tested")
    void preprocessorSymbols() {
        verify("#xini 1\n#define <w:DEV>\n#if <r:DEV>\na = 1\n#elif !<r:DEV> && X\nb = 2\n#endif\n");
        verify("#xini 1\n#define <w:DEV>\n#undef <w:DEV>\n#ifdef <r:DEV>\na = 1\n#endif\n#ifndef <r:DEV>\n#endif\n"
                + "#if defined(<r:DEV>)\n#endif\n");
        verify("#xini 1\n#define <w:app.debug>\n#if <r:app.debug> == true\n#endif\n"
                + "#ifdef <r:app.debug>\n#endif\n");
        verify("#xini 1.1\n#define <w:DEV>\n#if false\n#elifdef <r:DEV>\n#elifndef <r:DEV>\n#endif\n");
        verify("#xini 1\n#if false\n#if <r:HOST>\nk = 1\n#endif\n#endif\n#if <r:HOST>\nHOST = 1\n#endif\n");
        silent("#xini 1\n#define LEVEL ", "3", "\n#if LEVEL > 2\n#endif\n");
    }

    /**
     * Verifies that an empty document answers nothing.
     */
    @Test
    @DisplayName("an empty document has no marks")
    void emptyDocument() {
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, "")) {
            assertThat(marks(open, 0)).isEmpty();
        }
    }

    /**
     * Verifies that a cancelled request ends with the cancellation.
     */
    @Test
    @DisplayName("a cancelled request ends with the cancellation")
    void cancelled() {
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, "#xini 1\nk = 1\n")) {
            final FilePosition position = new FilePosition(open.file(), 8);
            try (CancellationSource source = CancellationSource.create()) {
                source.cancel();
                assertThatThrownBy(() -> open.analysis().documentHighlights(position, source.token()))
                        .isInstanceOf(CancelledException.class);
            }
        }
    }

    /**
     * Verifies names that equal a part of the module before them.
     */
    @Test
    @DisplayName("an item is marked by its own name, not by a module part of the same spelling")
    void moduleNamesake() {
        final String lib = "#xini 1\n#module app.net\n#scripts allow\n"
                + "script { pub fn net(n: int) -> int { n } pub const app: int = 1; }\n";
        verify(USES + "a: int = ${ app.net::<r:net>(2) + app.net::<r:net>(3) }\n", lib);
        verify(USES + "a: int = ${ app.net::<r:app> + app.net::<r:app> }\n", lib);
    }

    /**
     * Verifies an enum that is written through another name.
     */
    @Test
    @DisplayName("a variant keeps its own mark when its enum is written through an alias")
    void enumAlias() {
        final String own = HEAD + "script {\n    enum Mode { Fast, Slow }\n    type M = Mode;\n";
        verify(own.replace("Fast", "<w:Fast>") + "    fn g() -> Mode { M::<r:Fast> }\n"
                + "    fn f(m: Mode) -> int { match m { M::<r:Fast> => 1, Mode::Slow => 2 } }\n}\n");
        verify(own.replace("type M", "type <w:M>") + "    fn g() -> <r:M> { <r:M>::Fast }\n"
                + "    fn f(m: Mode) -> int { match m { <r:M>::Fast => 1, Mode::Slow => 2 } }\n}\n");
        final String lib = "#xini 1\n#module app.net\n#scripts allow\nscript { pub enum Mode { Fast, Slow } }\n";
        verify(USES + "script {\n    use app.net::Mode as <w:M>;\n    fn g() -> <r:M> { <r:M>::Fast }\n"
                + "    fn f(m: <r:M>) -> int { match m { <r:M>::Fast => 1, <r:M>::Slow => 2 } }\n}\n", lib);
        verify(USES + "script {\n    use app.net::Mode as M;\n    fn g() -> M { M::<r:Slow> }\n"
                + "    fn f(m: M) -> int { match m { M::Fast => 1, M::<r:Slow> => 2 } }\n}\n", lib);
        verify(USES + "script {\n    fn g() -> app.net::<r:Mode> { app.net::<r:Mode>::Fast }\n}\n", lib);
    }

    /**
     * Verifies that an alias is a name of its own.
     */
    @Test
    @DisplayName("an alias of an import is its own name, apart from the imported one")
    void aliases() {
        final String lib = "#xini 1\n#module app.net\n#scripts allow\npub unit Ticks { t = 1 }\n"
                + "script { pub fn twice(n: int) -> int { n * 2 } pub const TOP: int = 3;\n"
                + "pub struct P { x: int } }\n";
        verify(USES + "script { use app.net::twice as <w:dbl>; }\na: int = ${ <r:dbl>(1) + app.net::twice(2) }\n",
                lib);
        verify(USES + "script { use app.net::<r:twice> as dbl; }\na: int = ${ dbl(1) + app.net::<r:twice>(2) }\n",
                lib);
        verify(USES + "script { use app.net::TOP as <w:MAX>; }\na: int = ${ <r:MAX> + app.net::TOP }\n", lib);
        verify(USES + "script {\n    use app.net::P as <w:Q>;\n    fn f() -> <r:Q> { <r:Q> { x: 1 } }\n}\n", lib);
        verify(USES + "script {\n    use app.net::Ticks as <w:T>;\n"
                + "    fn f() -> <r:T> { let a: <r:T> = 1t; <r:T>::t(2) }\n}\n", lib);
    }

    /**
     * Verifies a read that names the module whose own definition it wants.
     */
    @Test
    @DisplayName("a read of another file's own definition is not the key of this file")
    void definingFile() {
        final String lib = "#xini 1\n#module app.base\n#scripts allow\n[s]\nk: int = 5\n";
        verify(USES + "[s]\n<w:k>: int = 1\nown: int = ${ self.<r:k> }\n"
                + "far: int = ${ app.base::root.s.k }\n", lib);
        verify(USES + "[s]\nk: int = 1\nown: int = ${ self.k }\n"
                + "far: int = ${ app.base::root.s.<r:k> + app.base::root.s.<r:k> }\n", lib);
        verify(USES + "[<w:s>]\nk: int = 1\nown: int = ${ root.<r:s>.k }\n"
                + "far: int = ${ app.base::root.s.k }\n", lib);
    }

    /**
     * Verifies units below a list, a map and a pattern.
     */
    @Test
    @DisplayName("units inside lists, maps and patterns are marked")
    void nestedUnits() {
        verify("#xini 1\nunit Ticks { t = 1, <w:sec> = 20t }\na: List<Ticks> = [5<r:sec>, 2t, 1<r:sec>]\n"
                + "b: Map<string, Ticks> = {x = 5<r:sec>, y = 1t}\nc: List<List<Ticks>> = [[1<r:sec>], [2t]]\n");
        verify(HEAD + "unit Ticks { t = 1, <w:sec> = 20t }\nscript {\n    fn f(a: Ticks) -> int { match a {"
                + " 5<r:sec> => 1, 1t | 2<r:sec> => 2, _ => 3 } }\n}\n");
    }

    /**
     * Verifies names with characters outside the letters of one code unit.
     */
    @Test
    @DisplayName("names with combining marks and surrogate pairs are marked whole")
    void composedNames() {
        verify(HEAD + "[s]\n<w:x\u0301y>: int = 1\na: int = ${ self.<r:x\u0301y> + root.s.<r:x\u0301y> }\n");
        verify(HEAD + "[s]\n<w:\uD835\uDCB3y>: int = 1\na: int = ${ self.<r:\uD835\uDCB3y> }\n");
        verify(HEAD + "a: int = ${ let <w:x\u0301y> = 1; <r:x\u0301y> + <r:x\u0301y> }\n");
    }

    /**
     * Verifies a key that needs quotes.
     */
    @Test
    @DisplayName("a quoted key with an escaped quote is marked whole")
    void quotedKey() {
        verify(HEAD + "[s]\n<w:\"a\\\"b\">: int = 1\na: int = ${ self.<r:\"a\\\"b\"> + root.s.<r:\"a\\\"b\"> }\n");
    }

    /**
     * Verifies a parameter beside a destructured field of the same spelling.
     */
    @Test
    @DisplayName("a closure parameter keeps its uses beside a field of the same name")
    void fieldNamesake() {
        verify(HEAD + "script {\n    struct P { x: int }\n    fn f(p: P) -> int {\n"
                + "        let g = |P { x: a }: P, <w:x>: int| a + <r:x>;\n        g(p, 1)\n    }\n}\n");
        verify(HEAD + "script {\n    struct P { x: int }\n    fn f(p: P) -> int {\n"
                + "        let g = |P { x: <w:a> }: P, x: int| <r:a> + x;\n        g(p, 1)\n    }\n}\n");
    }

    /**
     * Verifies functions that are entries of a section.
     */
    @Test
    @DisplayName("a function of a section is marked at its declaration and its calls")
    void sectionFunction() {
        verify(HEAD + "[s]\nfn <w:f>(n: int) -> int { n }\na: int = ${ self.<r:f>(1) + root.s.<r:f>(2) }\n"
                + "[t]\nfn f(n: int) -> int { n }\n");
        verify(HEAD + "fn <w:f>(n: int) -> int { n }\na: int = ${ self.<r:f>(1) + root.<r:f>(2) }\n");
    }

    /**
     * Verifies a section that is a step of a longer path.
     */
    @Test
    @DisplayName("a section in the middle of a path is marked with its header")
    void sectionInPath() {
        verify(HEAD + "[<w:s>]\ny: int = 1\na: int = ${ root.<r:s>.y + self.y }\n"
                + "mut fn f() { root.<r:s>.y = 2; }\n");
        verify(HEAD + "[<w:s.deep>]\ny: int = 1\na: int = ${ root.s.<r:deep>.y }\n[s]\nz: int = 1\n");
        verify(HEAD + "[s.deep]\ny: int = 1\na: int = ${ root.<r:s>.deep.y }\n[<w:s>]\nz: int = 1\n");
    }

    /**
     * Verifies that equal spellings of different declarations stay apart.
     */
    @Test
    @DisplayName("a variant and a unit belong to their own type")
    void namesakes() {
        verify(HEAD + "script {\n    enum A { <w:On>, Off }\n    enum B { On, Off }\n"
                + "    fn a() -> A { A::<r:On> }\n    fn b() -> B { B::On }\n}\n");
        verify("#xini 1\nunit A { t = 1, <w:sec> = 20t }\nunit B { f = 1, sec = 60f }\n"
                + "a: A = 5<r:sec>\nb: B = 5sec\n");
    }

    /**
     * Verifies that a request that is cancelled while it runs ends, wherever it is, and spoils no later request.
     */
    @Test
    @DisplayName("a cancellation during the request ends it and leaves the next answer whole")
    void cancelledDuring() {
        final StringBuilder text = new StringBuilder(HEAD + "[s]\nk: int = 1\n");
        for (int line = 0; line < 3_000; line++) {
            text.append("a").append(line).append(": int = ${ self.k }\n");
        }
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/cancelled.xini", text.toString())) {
            final FilePosition position = new FilePosition(open.file(), text.indexOf("k: int"));
            assertThat(open.analysis().documentHighlights(position, Cancellation.none())).hasSize(3_001);
            for (final boolean fresh : List.of(true, false)) {
                for (final int share : List.of(1, 4, 8, 12, 15)) {
                    if (fresh) {
                        open.update(text.append("\n").toString(), List.of());
                    }
                    final AtomicInteger polls = new AtomicInteger();
                    assertThat(open.analysis().documentHighlights(position, () -> polls.incrementAndGet() < 0))
                            .hasSize(3_001);
                    if (fresh) {
                        open.update(text.append("\n").toString(), List.of());
                    }
                    final AtomicInteger left = new AtomicInteger(Math.max(1, polls.get() * share / 16));
                    assertThatThrownBy(() -> open.analysis()
                            .documentHighlights(position, () -> left.decrementAndGet() < 0))
                            .as("fresh %s, share %d of %d polls", fresh, share, polls.get())
                            .isInstanceOf(CancelledException.class);
                    assertThat(open.analysis().documentHighlights(position, Cancellation.none())).hasSize(3_001);
                }
            }
        }
    }

    /**
     * Verifies that marks and references stop at their limit.
     */
    @Test
    @DisplayName("at most 10,000 marks and references are returned")
    void limit() {
        final StringBuilder text = new StringBuilder("#xini 1\nunit Ticks { t = 1, sec = 20t }\n");
        for (int line = 0; line < 101; line++) {
            text.append("a").append(line).append(": List<Ticks> = [1sec").append(", 1sec".repeat(99)).append("]\n");
        }
        try (XiniAnalysis open = XiniAnalysis.open("file:///w/limit.xini", text.toString())) {
            final FilePosition position = new FilePosition(open.file(), text.indexOf("sec ="));
            final List<DocumentHighlight> marks = open.analysis().documentHighlights(position, Cancellation.none());
            assertThat(marks).hasSize(10_000);
            assertThat(marks.getFirst().range().start()).isEqualTo(28);
            assertThat(open.analysis().references(position, true, Cancellation.none())).hasSize(10_000);
        }
    }

    /**
     * Verifies keys whose list or map has units, secret ones included.
     */
    @Test
    @DisplayName("a key with a list of units is marked, and so are the units of a secret list")
    void listWithUnits() {
        verify("#xini 1\n#scripts allow\nunit Ticks { t = 1 }\n<w:a>: List<Ticks> = [5t]\n"
                + "b: int = ${ self.<r:a>.len() }\n");
        final String head = "#xini 1\nunit Ticks { t = 1, <w:sec> = 20t }\n";
        verify(head + "secret a: List<Ticks> = [5<r:sec>, 1t]\nc: Ticks = 1<r:sec>\n");
        verify(head + "secret a: Map<string, Ticks> = {x = 5<r:sec>}\nc: Ticks = 1<r:sec>\n");
    }

    /**
     * Verifies struct literals and patterns that are written through a type alias.
     */
    @Test
    @DisplayName("a struct written through a type alias belongs to the alias")
    void structAlias() {
        final String struct = "script {\n    struct P { x: int }\n    type Q = P;\n";
        final String body = "    fn f() -> Q { Q { x: 1 } }\n    fn g(q: P) -> int { let Q { x } = q; x }\n"
                + "    fn h(q: P) -> int { match q { Q { x: 2 } => 1, P { x } => x } }\n}\n";
        verify(HEAD + struct.replace("type Q", "type <w:Q>") + body.replace("Q", "<r:Q>"));
        verify(HEAD + struct.replace("struct P", "struct <w:P>").replace("= P", "= <r:P>")
                + body.replace("P", "<r:P>"));
        final String lib = "#xini 1\n#module app.net\n#scripts allow\n"
                + "script { pub struct P { x: int } pub type Q = P; }\n";
        verify(USES + "script {\n    use app.net::<r:Q>;\n    fn f() -> <r:Q> { <r:Q> { x: 1 } }\n"
                + "    fn g() -> app.net::P { app.net::P { x: 1 } }\n    fn h() -> app.net::<r:Q> {"
                + " app.net::<r:Q> { x: 1 } }\n}\n", lib);
        verify(USES + "script {\n    use app.net::Q as <w:R>;\n    fn f() -> <r:R> { <r:R> { x: 1 } }\n}\n", lib);
    }

    /**
     * Verifies that a path without a name of its own is no mark.
     */
    @Test
    @DisplayName("self alone and an index in quotes have no marks")
    void pathWithoutName() {
        silent(HEAD + "[s]\np: int = 1\na: int = ${ ", "root[\"s\"][\"p\"]", " + self.p }\n");
        silent(HEAD + "[s]\np: int = 1\na: int = ${ let s = ", "self", "; s.p + self.p }\n");
    }

    /**
     * Verifies the marks at both ends of every marked name in a file that includes a module.
     *
     * @param marked the document with its marks
     * @param included the text of the included module
     */
    private static void verify(@NotNull final String marked, @NotNull final String included) {
        final Fixture fixture = Fixture.of(marked);
        assertThat(fixture.marks()).isNotEmpty();
        final MapFileLoader disk = new MapFileLoader().put("file:///w/lib.xini", included);
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, fixture.text(), XiniLanguageFeatures.create(), disk)) {
            for (final int caret : fixture.carets()) {
                assertThat(marks(open, caret)).as("caret %d in %s", caret, marked).isEqualTo(fixture.marks());
            }
        }
    }

    /**
     * Opens a marked fixture and expects the same marks from both ends of every marked name.
     *
     * @param marked the fixture text with its marks
     */
    private static void verify(@NotNull final String marked) {
        final Fixture fixture = Fixture.of(marked);
        assertThat(fixture.marks()).isNotEmpty();
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, fixture.text())) {
            for (final int caret : fixture.carets()) {
                assertThat(marks(open, caret)).as("caret %d in %s", caret, marked).isEqualTo(fixture.marks());
            }
        }
    }

    /**
     * Expects no mark at any offset of one part of a fixture, nor a mark inside it from a caret elsewhere.
     *
     * @param before the text in front of the part
     * @param part the silent part
     * @param after the text behind the part
     */
    private static void silent(@NotNull final String before, @NotNull final String part, @NotNull final String after) {
        final String text = before + part + after;
        final int end = before.length() + part.length();
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, text)) {
            for (int offset = 0; offset <= text.length(); offset++) {
                final FilePosition position = new FilePosition(open.file(), offset);
                for (final DocumentHighlight mark : open.analysis().documentHighlights(position, Cancellation.none())) {
                    assertThat(mark.range().end() <= before.length() || mark.range().start() >= end)
                            .as("offset %d marks %s in %s", offset, mark.range(), text).isTrue();
                    assertThat(offset <= before.length() || offset >= end).as("offset %d in %s", offset, text).isTrue();
                }
            }
        }
    }

    /**
     * Requests the marks at a caret position.
     *
     * @param open the open document
     * @param offset the caret offset
     * @return every mark as {@code start-end KIND}
     */
    @NotNull
    private static List<String> marks(@NotNull final XiniAnalysis open, final int offset) {
        final List<String> result = new ArrayList<>();
        for (final DocumentHighlight mark : open.analysis().documentHighlights(new FilePosition(open.file(), offset),
                Cancellation.none())) {
            result.add(mark.range().start() + "-" + mark.range().end() + " " + mark.kind());
        }
        return result;
    }

    /**
     * A fixture without its marks.
     *
     * @param text the document text
     * @param marks the expected marks as {@code start-end KIND}
     * @param carets the start and the end of every marked name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull String text, @NotNull List<String> marks, @NotNull List<Integer> carets) {

        /**
         * Removes the marks of a fixture text.
         *
         * @param marked the text with {@code <w:name>} and {@code <r:name>}
         * @return the plain text and its marks
         */
        @NotNull
        static Fixture of(@NotNull final String marked) {
            final StringBuilder text = new StringBuilder();
            final List<String> marks = new ArrayList<>();
            final List<Integer> carets = new ArrayList<>();
            int at = 0;
            while (at < marked.length()) {
                final boolean write = marked.startsWith("<w:", at);
                if (!write && !marked.startsWith("<r:", at)) {
                    text.append(marked.charAt(at++));
                    continue;
                }
                final int end = marked.indexOf('>', at);
                final int start = text.length();
                text.append(marked, at + 3, end);
                marks.add(start + "-" + text.length() + (write ? " WRITE" : " READ"));
                carets.add(start);
                carets.add(text.length());
                at = end + 1;
            }
            return new Fixture(text.toString(), List.copyOf(marks), List.copyOf(carets));
        }
    }
}
