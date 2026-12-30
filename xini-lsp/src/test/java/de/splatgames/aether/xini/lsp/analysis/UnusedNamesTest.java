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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which names the editor greys because nothing uses them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class UnusedNamesTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/unused.xini";

    /**
     * The header of a file with scripts.
     */
    private static final String HEADER = "#xini 1.1\n#scripts allow\n";

    @Test
    @DisplayName("a function nothing calls is greyed and a called one is not")
    void unusedFunctionIsGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn idle() -> int = 1;\n"
                + "fn busy() -> int = 2;\n"
                + "}\n"
                + "k = ${ busy() }\n"))
                .containsExactly("function `idle` is never used");
    }

    @Test
    @DisplayName("a function that only a documentation comment names is greyed")
    void commentIsNoUse() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn idle() -> int = 1;\n"
                + "}\n"
                + "/// See [idle].\n///\n/// @see idle\n"
                + "k = 1\n"))
                .containsExactly("function `idle` is never used");
    }

    @Test
    @DisplayName("an import from the library that nothing uses is greyed")
    void unusedLibraryImportIsGreyed() {
        assertThat(unused("#xini 1.1\n#scripts allow\n"
                + "script {\n"
                + "use xini.prelude::clamp as limit;\n"
                + "use xini.prelude::max;\n"
                + "use xini.prelude::min as least;\n"
                + "}\n"
                + "k = ${ least(1, 2) }\n"))
                .containsExactly("import `limit` is never used", "import `max` is never used");
    }

    @Test
    @DisplayName("a type with the name of a built-in one is used at a key, but not by the path of the library")
    void ownTypeNames() {
        final String list = "unit List: long { li = 1 }\n";
        assertThat(unused(HEADER + list + "a: List = 1li\n")).isEmpty();
        assertThat(unused(HEADER + list + "a: xini.prelude::List<int> = [1]\n"))
                .containsExactly("quantity type `List` is never used");
        assertThat(unused(HEADER + "script {\nuse xini.prelude::List as Seq;\n}\na: Seq<int> = [1]\n")).isEmpty();
        assertThat(unused(HEADER + "script {\nuse xini.prelude::List as Seq;\n}\na: List<int> = [1]\n"))
                .containsExactly("import `Seq` is never used");
    }

    @Test
    @DisplayName("a function that only calls itself is greyed")
    void recursionIsNoUse() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn down(n: int) -> int = if n == 0 { 0 } else { down(n - 1) };\n"
                + "}\n"))
                .containsExactly("function `down` is never used");
    }

    @Test
    @DisplayName("functions that only unused functions call are greyed with them")
    void callsFromUnusedFunctionsDoNotCount() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn outer() -> int = inner();\n"
                + "fn inner() -> int = outer();\n"
                + "}\n"))
                .containsExactly("function `outer` is never used", "function `inner` is never used");
    }

    @Test
    @DisplayName("a function passed on as a value is used")
    void functionValueIsAUse() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn twice(n: int) -> int = n * 2;\n"
                + "}\n"
                + "k: List<int> = ${ [1, 2].map(twice) }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("constants, aliases, structs and enums nothing names are greyed")
    void otherDeclarationsAreGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "const MAX: int = 5;\n"
                + "type Name = string;\n"
                + "struct Point { x: int }\n"
                + "enum Mode { On, Off }\n"
                + "}\n"))
                .containsExactly("constant `MAX` is never used", "type alias `Name` is never used",
                        "struct `Point` is never used",
                        "enum `Mode` is never used");
    }

    @Test
    @DisplayName("constants, aliases, structs and enums in use stay as they are")
    void usedDeclarationsAreNotGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "const MAX: int = 5;\n"
                + "type Name = string;\n"
                + "struct Point { x: int, name: Name }\n"
                + "enum Mode { On, Off }\n"
                + "fn mode(m: Mode) -> int = match m { Mode::On => 1, Mode::Off => 2 };\n"
                + "fn x(p: Point) -> int = p.x;\n"
                + "}\n"
                + "k = ${ x(Point { x: MAX, name: \"a\" }) + mode(Mode::On) }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("a method and an associated function nothing calls are greyed")
    void unusedMethodsAreGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "struct Point { x: int }\n"
                + "impl Point {\n"
                + "fn origin() -> Point = Point { x: 0 };\n"
                + "fn at(x: int) -> Point = Point { x: x };\n"
                + "fn left(self) -> int = self.x;\n"
                + "fn right(self) -> int = self.x + 1;\n"
                + "}\n"
                + "}\n"
                + "k = ${ Point::at(3).left() }\n"))
                .containsExactly("associated function `origin` is never used", "method `right` is never used");
    }

    @Test
    @DisplayName("a used method does not make a function of the same name used")
    void methodAndFunctionOfOneNameAreKeptApart() {
        assertThat(unused(HEADER
                + "script {\n"
                + "enum Mode { On }\n"
                + "impl Mode {\n"
                + "fn rate(self) -> int = 1;\n"
                + "}\n"
                + "@deprecated(\"call mode.rate()\")\n"
                + "fn rate(mode: Mode) -> int = mode.rate();\n"
                + "}\n"
                + "k = ${ Mode::On.rate() }\n"))
                .containsExactly("function `rate` is never used");
    }

    @Test
    @DisplayName("an own to_string that nobody calls is greyed, because the runtime never calls it by itself")
    void ownToStringNobodyCallsIsGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "struct Point { x: int }\n"
                + "impl Point {\n"
                + "fn to_string(self) -> string = \"p\";\n"
                + "}\n"
                + "}\n"
                + "k = ${ Point { x: 1 }.x }\n"))
                .containsExactly("method `to_string` is never used");
    }

    @Test
    @DisplayName("an own to_string that a script calls is not greyed")
    void ownToStringThatIsCalledIsUsed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "struct Point { x: int }\n"
                + "impl Point {\n"
                + "fn to_string(self) -> string = \"p\";\n"
                + "}\n"
                + "}\n"
                + "k = ${ Point { x: 1 }.to_string() }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("the parameters of an open or overriding function are prescribed and keep their colour")
    void prescribedParametersAreNotGreyed() {
        final String text = HEADER + "#include 'base.xini'\n"
                + "override fn f(y: int) -> int = 2\n"
                + "open fn g(x: int) -> int = 1\n"
                + "fn h(z: int) -> int = 3\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            fixture.overlay("file:///w/base.xini", HEADER + "open fn f(x: int) -> int = 1\n");
            assertThat(unused(fixture, text)).containsExactly("parameter `z` is never used");
        }
    }

    @Test
    @DisplayName("@allow(\"unused\") silences the hint and the warning inside the item")
    void allowSilencesTheItem() {
        final String text = HEADER
                + "script {\n"
                + "@allow(\"unused\")\n"
                + "fn idle(p: int) -> int { let q = 1; 2 }\n"
                + "fn other(p: int) -> int = 3;\n"
                + "}\n";
        assertThat(unused(text)).containsExactly("function `other` is never used", "parameter `p` is never used");
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            final List<String> warnings = new ArrayList<>();
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                if ("XINI2801".equals(String.valueOf(item.diagnostic().code()))) {
                    warnings.add(text.substring(item.range().start(), item.range().end()));
                }
            }
            assertThat(warnings).isEmpty();
        }
    }

    @Test
    @DisplayName("a parameter the body never reads is greyed in functions, methods and keys")
    void unusedParametersAreGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "struct Point { x: int }\n"
                + "impl Point {\n"
                + "fn add(self, left: int, right: int) -> int = self.x + left;\n"
                + "}\n"
                + "fn pick(first: int, second: int) -> int = second;\n"
                + "}\n"
                + "k = ${ Point { x: 1 }.add(1, 2) + pick(1, 2) }\n"
                + "fn scale(by: int, offset: int) -> int = by * 2\n"))
                .containsExactly("parameter `right` is never used", "parameter `first` is never used",
                        "parameter `offset` is never used");
    }

    @Test
    @DisplayName("a closure parameter the body never reads is greyed")
    void unusedClosureParameterIsGreyed() {
        assertThat(unused(HEADER
                + "k: List<int> = ${ [1, 2].map(|n| 3) }\n"
                + "j: List<int> = ${ [1, 2].map(|n| n + 1) }\n"))
                .containsExactly("parameter `n` is never used");
    }

    @Test
    @DisplayName("a parameter whose name only an inner closure reads is greyed")
    void shadowedParameterIsGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn f(n: int) -> List<int> = [1].map(|n| n + 1);\n"
                + "}\n"
                + "k = ${ f(1) }\n"))
                .containsExactly("parameter `n` is never used");
    }

    @Test
    @DisplayName("a parameter read in a template, a capture or a shorthand field is used")
    void templatesAndShorthandsReadParameters() {
        assertThat(unused(HEADER
                + "script {\n"
                + "struct Point { x: int }\n"
                + "fn text(a: int) -> string = \"\\{a}\";\n"
                + "fn all(b: int) -> List<int> = [1].map(|n| n + b);\n"
                + "fn point(x: int) -> Point = Point { x };\n"
                + "}\n"
                + "k = ${ text(1) }\n"
                + "l = ${ all(1) }\n"
                + "m = ${ point(1).x }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("names that begin with an underscore are not greyed")
    void underscoreNamesAreNotGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn _idle(_n: int) -> int = kept();\n"
                + "fn kept() -> int = 1;\n"
                + "}\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("public items of a module may be used by other files")
    void publicItemsOfAModuleAreNotGreyed() {
        assertThat(unused(HEADER
                + "#module demo.base\n"
                + "script {\n"
                + "pub fn out() -> int = inner();\n"
                + "fn inner() -> int = 1;\n"
                + "fn idle() -> int = 1;\n"
                + "pub struct P { x: int }\n"
                + "impl P {\n"
                + "fn far(self) -> int = 1;\n"
                + "}\n"
                + "}\n"
                + "pub unit Ticks { t = 1 }\n"))
                .containsExactly("function `idle` is never used");
    }

    @Test
    @DisplayName("keys, functions of sections and checks are read by the application")
    void keysFunctionsAndChecksAreNotGreyed() {
        assertThat(unused(HEADER
                + "[a]\n"
                + "b = 1\n"
                + "fn go(n: int) -> int = n\n"
                + "check fine = self.b > 0\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("what only an inactive branch names is not greyed")
    void inactiveBranchIsAUse() {
        assertThat(unused(HEADER
                + "script {\n"
                + "fn hidden(n: int) -> int = n;\n"
                + "const LIMIT: int = 1;\n"
                + "}\n"
                + "#if false\n"
                + "k = ${ hidden(LIMIT) }\n"
                + "#endif\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("a file with an error gets a hint only for an item whose name stands nowhere else")
    void errorsSilenceTheHints() {
        assertThat(unusedDespiteErrors(HEADER
                + "use xini.prelude::min;\n"
                + "unit Health { hp = 1 }\n"
                + "script {\n"
                + "use xini.prelude::max;\n"
                + "fn wrong(n: int) -> int = \"a\";\n"
                + "fn idle() -> int = 1;\n"
                + "fn plain() -> int = 1;\n"
                + "fn named() -> int = 1;\n"
                + "struct Box { width: int }\n"
                + "impl Box { fn half(self) -> int = 1; }\n"
                + "}\n"
                + "a = plain()\n"
                + "b = ${ missing(named) }\n"))
                .containsExactly("function `wrong` is never used", "function `idle` is never used");
    }

    @Test
    @DisplayName("a host declaration is not greyed and the call of a missing host function hides no use")
    void externDeclarationsAreNotGreyed() {
        assertThat(unused(HEADER
                + "script {\n"
                + "extern fn f(x: int) -> int;\n"
                + "struct P { x: int }\n"
                + "impl P {\n"
                + "fn sum(self) -> int = self.x;\n"
                + "}\n"
                + "fn p(n: int) -> P = P { x: n };\n"
                + "}\n"
                + "r: int = ${ host::f(p(1).sum()) }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("a quantity type is used by its name or by a literal in one of its units")
    void unusedQuantityTypeIsGreyed() {
        assertThat(unused("#xini 1.1\n"
                + "unit Ticks { t = 1, sec = 20t }\n"
                + "unit Health { hp = 1 }\n"
                + "unit Mana { mp = 1 }\n"
                + "a: Ticks = 5t\n"
                + "b: List<Mana> = [1mp]\n"))
                .containsExactly("quantity type `Health` is never used");
    }

    @Test
    @DisplayName("a unit in a script uses its quantity type")
    void unitInAScriptUsesItsType() {
        assertThat(unused(HEADER
                + "unit Ticks { t = 1, sec = 20t }\n"
                + "unit Health { hp = 1 }\n"
                + "unit Mana { mp = 1 }\n"
                + "a = ${ 5t / 1t }\n"
                + "b = ${ 3.hp / 1.hp }\n"))
                .containsExactly("quantity type `Mana` is never used");
    }

    @Test
    @DisplayName("a parameter of a secret function is greyed like any other")
    void secretFunction() {
        assertThat(unused(HEADER
                + "secret fn f(password: int) -> int = 1\n"))
                .containsExactly("parameter `password` is never used");
    }

    @Test
    @DisplayName("a type and a function named through the file's own module are used")
    void ownModuleNameIsAUse() {
        assertThat(unused(HEADER
                + "#module demo.own\n"
                + "script {\n"
                + "fn one() -> int = 1;\n"
                + "struct P { x: int }\n"
                + "}\n"
                + "k = ${ demo.own::one() + demo.own::P { x: 1 }.x }\n"))
                .isEmpty();
    }

    @Test
    @DisplayName("an import is greyed at its alias unless a name or a unit of it is used")
    void unusedImportsAreGreyed() {
        final String text = HEADER + "#include 'base.xini'\nscript {\nuse demo.base::Ticks;\nuse demo.base::Health;\n"
                + "use demo.base::one;\nuse demo.base::two as zwei;\nuse demo.base::three as drei;\n}\n"
                + "a = ${ one() + drei() }\nb = ${ 5t / 1t }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            fixture.overlay("file:///w/base.xini", HEADER + "#module demo.base\npub unit Ticks { t = 1 }\n"
                    + "pub unit Health { hp = 1 }\nscript {\npub fn one() -> int = 1;\npub fn two() -> int = 2;\n"
                    + "pub fn three() -> int = 3;\n}\n");
            assertThat(unused(fixture, text)).containsExactly("import `Health` is never used",
                    "import `zwei` is never used");
        }
    }

    @Test
    @DisplayName("the warning of an unused local carries the tag at the name and that of an unused value does not")
    void unusedLocalsAreTagged() {
        final String text = HEADER + "a = ${\nlet idle = 1;\n2;\nlet (x, y) = (1, 2);\n"
                + "match Some(1) { Some(n) => x, None => 0 }\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            final List<String> found = new ArrayList<>();
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                found.add(Objects.requireNonNull(item.diagnostic().code()) + " "
                        + text.substring(item.range().start(), item.range().end()) + " "
                        + item.diagnostic().tags());
            }
            assertThat(found).containsExactlyInAnyOrder("XINI2801 idle [UNNECESSARY]", "XINI2801 2; []",
                    "XINI2801 y [UNNECESSARY]", "XINI2801 n [UNNECESSARY]");
        }
    }

    @Test
    @DisplayName("the client receives an unused function as a hint with the unnecessary tag on its name")
    void clientReceivesTheTagOfAnUnusedFunction() {
        final String uri = "file:///workspace/unused.xini";
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(uri, "xini", HEADER + "script {\n  fn idle() -> int { let hearts = 1; 2 }\n}\n");

            final LspPublishDiagnosticsParams published = client.awaitDiagnostics(uri);
            assertThat(published.diagnostics()).hasSize(2);
            final LspDiagnostic local = published.diagnostics().stream()
                    .filter(item -> "XINI2801".equals(item.code())).findFirst().orElseThrow();
            assertThat(local.severity()).isEqualTo(2);
            assertThat(local.tags()).containsExactly(1);
            final LspDiagnostic hint = published.diagnostics().stream()
                    .filter(item -> "XINI7202".equals(item.code())).findFirst().orElseThrow();
            assertThat(hint.severity()).isEqualTo(4);
            assertThat(hint.tags()).containsExactly(1);
            assertThat(hint.range().start().line()).isEqualTo(3);
            assertThat(hint.range().start().character()).isEqualTo(5);
            assertThat(hint.range().end().line()).isEqualTo(3);
            assertThat(hint.range().end().character()).isEqualTo(9);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Returns the messages of the greyed names of a file.
     *
     * @param text the file
     * @return the messages in the order of the file
     */
    @NotNull
    private static List<String> unused(@NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                assertThat(item.diagnostic().severity()).as("a fixture must not have an error: %s",
                        item.diagnostic().message().toPlainString()).isNotEqualTo(Severity.ERROR);
            }
            return unused(fixture, text);
        }
    }

    /**
     * Returns the messages of the greyed names of a file that may have errors.
     *
     * @param text the file
     * @return the messages in the order of the file
     */
    @NotNull
    private static List<String> unusedDespiteErrors(@NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            return unused(fixture, text);
        }
    }

    /**
     * Returns the messages of the greyed names of the open document and checks severity, tag and span of each.
     *
     * @param fixture open analysis fixture
     * @param text the text of the open document
     * @return the messages in the order of the file
     */
    @NotNull
    private static List<String> unused(@NotNull final XiniAnalysis fixture, @NotNull final String text) {
        final List<String> messages = new ArrayList<>();
        for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
            if (!"XINI7202".equals(String.valueOf(item.diagnostic().code()))) {
                continue;
            }
            final String message = item.diagnostic().message().toPlainString();
            assertThat(item.diagnostic().severity()).isEqualTo(Severity.HINT);
            assertThat(item.diagnostic().tags()).containsExactly(DiagnosticTag.UNNECESSARY);
            assertThat(message).endsWith("`" + text.substring(item.range().start(), item.range().end())
                    + "` is never used");
            messages.add(message);
        }
        return messages;
    }
}
