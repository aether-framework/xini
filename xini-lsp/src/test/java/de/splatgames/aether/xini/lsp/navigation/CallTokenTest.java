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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the semantic tokens of called functions and methods, check names, module paths in front of {@code ::},
 * wildcards and locals that receive a changing method call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class CallTokenTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The included file that declares the module {@code skyharbor.units}.
     */
    private static final String UNITS = "file:///w/units.xini";

    /**
     * The declarations of the included module.
     */
    private static final String UNITS_TEXT = "#xini 1\n#module skyharbor.units\n"
            + "pub unit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n";

    /**
     * The ferry board of the harbor zone, with the module, its quantity and calls of every kind.
     */
    private static final String HARBOR = "#xini 1\n#module skyharbor.zones.harbor\n#scripts allow\n"
            + "#include 'units.xini'\n"
            + "[zones.harbor]\n"
            + "respawn: skyharbor.units::Ticks = 2sec\n"
            + "script {\n"
            + "    use skyharbor.units::Ticks;\n"
            + "    const PIER_STOP: Ticks = 20sec;\n"
            + "    pub fn ferry_departures(match_length: Ticks) -> List<Ticks> {\n"
            + "        let mut departures: List<Ticks> = [];\n"
            + "        let mut at: Ticks = PIER_STOP;\n"
            + "        while at < match_length {\n"
            + "            departures.push(at);\n"
            + "            at += PIER_STOP;\n"
            + "        }\n"
            + "        departures\n"
            + "    }\n"
            + "    pub fn ferry_board(match_length: Ticks) -> string {\n"
            + "        let departures = ferry_departures(match_length);\n"
            + "        match departures.len() {\n"
            + "            0 => \"no ferry during a match\",\n"
            + "            _ => \"ferries\",\n"
            + "        }\n"
            + "    }\n"
            + "}\n";

    /**
     * Verifies the owner's harbor lines: the changed local, the called method, the called function and the module
     * path of the {@code use} item and of the key annotation.
     */
    @Test
    @DisplayName("the harbor's calls, use item and module paths carry their tokens")
    void harborLines() {
        final MapFileLoader disk = new MapFileLoader().put(UNITS, UNITS_TEXT);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, HARBOR, XiniLanguageFeatures.create(), disk)) {
            final List<HighlightToken> tokens = highlights(fixture);
            final String text = HARBOR;
            assertThat(on(tokens, text, "departures.push", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "push", 0)).isEqualTo("method+defaultLibrary");
            assertThat(on(tokens, text, "len()", 0)).isEqualTo("method+defaultLibrary");
            assertThat(on(tokens, text, "departures.len", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "ferry_departures(match_length);", 0)).isEqualTo("function");
            assertThat(on(tokens, text, "use", 0)).isEqualTo("keyword");
            assertThat(on(tokens, text, "skyharbor.units::Ticks;", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "units::Ticks;", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "Ticks;", 0)).isEqualTo("type");
            assertThat(on(tokens, text, "skyharbor.units::Ticks =", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "units::Ticks =", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "Ticks =", 0)).isEqualTo("type");
            assertThat(on(tokens, text, "_ =>", 0)).isEqualTo("wildcard");
        }
    }

    /**
     * Verifies the tokens of paths into the library, of imports from it and of a function that hides one of it.
     */
    @Test
    @DisplayName("paths into the library and names that hide one of its functions carry their own tokens")
    void libraryPaths() {
        final String text = "#xini 1.1\n#scripts allow\nscript {\n use xini.prelude::max as larger;\n"
                + " fn clamp(n: int) -> int = n;\n fn f() -> int = larger(clamp(1), xini.prelude::min(2, 3));\n"
                + " fn g() -> xini.prelude::u16 = xini.prelude::u16::MAX;\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "xini.prelude::max", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "prelude::max", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "max as", 0)).isEqualTo("function+defaultLibrary");
            assertThat(on(tokens, text, "larger(", 0)).isEqualTo("function+defaultLibrary");
            assertThat(on(tokens, text, "clamp(1", 0)).isEqualTo("function");
            assertThat(on(tokens, text, "prelude::min", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "min(2", 0)).isEqualTo("function+defaultLibrary");
            assertThat(on(tokens, text, "u16 =", 0)).isEqualTo("type+defaultLibrary");
            assertThat(on(tokens, text, "u16::MAX", 0)).isEqualTo("type+defaultLibrary");
        }
    }

    /**
     * Verifies that a call of a local closure stays a local, while a call of a function is a function.
     */
    @Test
    @DisplayName("a called closure stays a local, a called function is a function")
    void closureCallStaysLocal() {
        final String text = "#xini 1\n#scripts allow\nscript { fn twice(n: int) -> int { n * 2 } "
                + "fn f() -> int { let add = |x: int| x + 1; add(twice(1)) } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "add(", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "twice(1", 0)).isEqualTo("function");
        }
    }

    /**
     * Verifies that a method is a method where its implementation block declares it and where a value calls it.
     */
    @Test
    @DisplayName("a method of an implementation block is a method declaration and call")
    void implMethod() {
        final String text = "#xini 1\n#scripts allow\nscript { struct Zone { cap: int } "
                + "impl Zone { fn room(self) -> int { self.cap } } "
                + "fn f(z: Zone) -> int { z.room() } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "room", 0)).isEqualTo("method+declaration");
            assertThat(on(tokens, text, "room", 1)).isEqualTo("method");
        }
    }

    /**
     * Verifies that the name of a check is a function declaration, as is the name of a function of a section.
     */
    @Test
    @DisplayName("the name of a check and of a section's function is a function declaration")
    void checkName() {
        final String text = "#xini 1\n#scripts allow\n[rules]\nlongest: int = 3\nmatch_length: int = 10\n"
                + "check respawn_fits_into_a_match = self.longest < self.match_length\n"
                + "fn doubled() -> int = self.longest * 2\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "respawn_fits_into_a_match", 0)).isEqualTo("function+declaration");
            assertThat(on(tokens, text, "doubled", 0)).isEqualTo("function+declaration");
        }
    }

    /**
     * Verifies that a check that another file's section declares again, the only place a check is named a second
     * time, is a function declaration in both files.
     */
    @Test
    @DisplayName("a check of an included section's path is a function declaration too")
    void checkOfIncludedSection() {
        final String base = "#xini 1\n#scripts allow\n[a]\nn: int = 3\ncheck base_ok = self.n > 0\n";
        final String text = "#xini 1\n#scripts allow\n#include 'base.xini'\n[a]\ncheck input_ok = self.n < 10\n";
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini", base);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "input_ok", 0)).isEqualTo("function+declaration");
            assertThat(on(tokens, text, "n < 10", 0)).isEqualTo("property");
        }
    }

    /**
     * Verifies that a single name in front of {@code ::} that names an enum stays the enum, while a module path in an
     * expression is a module.
     */
    @Test
    @DisplayName("an enum in front of its variant is no module")
    void enumIsNoModule() {
        final String text = "#xini 1\n#scripts allow\nscript { enum Mode { Fast, Slow } "
                + "fn f() -> Mode { Mode::Fast } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "Mode::Fast", 0)).isEqualTo("enum");
            assertThat(on(tokens, text, "Fast }", 0)).isEqualTo("enumMember");
        }
    }

    /**
     * Verifies that a constant read through a module path names the module and the constant.
     */
    @Test
    @DisplayName("a module path in an expression is a module")
    void modulePathInExpression() {
        final String lib = "#xini 1\n#module skyharbor.zones.harbor\n#scripts allow\n"
                + "script { pub const LOOT_TIER: int = 1; }\n";
        final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\n"
                + "tier: int = ${ skyharbor.zones.harbor::LOOT_TIER + 1 }\n";
        final MapFileLoader disk = new MapFileLoader().put("file:///w/lib.xini", lib);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "skyharbor", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "zones", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "harbor::", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "LOOT_TIER", 0)).isEqualTo("variable+readonly");
        }
    }

    /**
     * Verifies the tokens of a path into the library and of an own function with the name of a library function.
     */
    @Test
    @DisplayName("a path into the library is a module and a built-in name, an own function of that name is not")
    void libraryPathBesideOwnName() {
        final String text = "#xini 1.1\n#scripts allow\nscript { fn clamp(v: int) -> int = v; }\n"
                + "a = ${ xini.prelude::clamp(5, 1, 3) }\nb = ${ clamp(5) }\nc = ${ xini.prelude::u16::MAX }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "xini.prelude::clamp", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "prelude::clamp", 0)).isEqualTo("module");
            assertThat(on(tokens, text, "clamp(5, 1", 0)).isEqualTo("function+defaultLibrary");
            assertThat(on(tokens, text, "clamp(5) ", 0)).isEqualTo("function");
            assertThat(on(tokens, text, "u16", 0)).isEqualTo("type+defaultLibrary");
            assertThat(on(tokens, text, "MAX", 0)).isEqualTo("variable+readonly+defaultLibrary");
        }
    }

    /**
     * Verifies the tokens of the names that the standard library declares, one for each kind of name.
     */
    @Test
    @DisplayName("a built-in function, method, constant and constructor carry the mark of the standard library")
    void builtInNames() {
        final String text = "#xini 1\n#scripts allow\nscript { extern clock; }\na = ${ max(1, 2) }\n"
                + "b = ${ \"ab\".len() }\nc = ${ int::MAX }\nd: int? = ${ Some(1) }\ne: int? = ${ None }\n"
                + "f = ${ match [1].first() { Some(v) => v, None => 0 } }\ng = ${ clock::now() }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "max", 0)).isEqualTo("function+defaultLibrary");
            assertThat(on(tokens, text, "len", 0)).isEqualTo("method+defaultLibrary");
            assertThat(on(tokens, text, "int::", 0)).isEqualTo("type+defaultLibrary");
            assertThat(on(tokens, text, "MAX", 0)).isEqualTo("variable+readonly+defaultLibrary");
            assertThat(on(tokens, text, "Some", 0)).isEqualTo("enumMember+defaultLibrary");
            assertThat(on(tokens, text, "None", 0)).isEqualTo("enumMember+defaultLibrary");
            assertThat(on(tokens, text, "Some", 1)).isEqualTo("enumMember+defaultLibrary");
            assertThat(on(tokens, text, "None", 1)).isEqualTo("enumMember+defaultLibrary");
            assertThat(on(tokens, text, "now", 0)).isEqualTo("function+defaultLibrary");
        }
    }

    /**
     * Verifies that names which the file declares itself carry no mark of the standard library.
     */
    @Test
    @DisplayName("an own function and an own variant named like a built-in carry no library mark")
    void ownNamesLikeBuiltIns() {
        final String text = "#xini 1\n#scripts allow\nscript { enum Mine { Some(int), Other } "
                + "fn max(a: int, b: int) -> int = a; fn f() -> Mine? { Mine::Some(max(1, 2)) } }\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "max", 1)).isEqualTo("function");
            assertThat(on(tokens, text, "Some", 1)).isEqualTo("enumMember");
        }
    }

    /**
     * Verifies that no call, module or wildcard token lies in an inactive branch.
     */
    @Test
    @DisplayName("no call, module or wildcard token lies in an inactive branch")
    void noTokenInInactiveBranch() {
        final String text = "#xini 1\n#scripts allow\n#if false\nscript { fn g(v: List<int>) -> int "
                + "{ match v.len() { 0 => g(v), _ => max(1, int::MAX) } } }\np: u16 = 1\n#endif\nc = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int from = text.indexOf("#if false");
            final int to = text.indexOf("#endif");
            assertThat(highlights(fixture)).filteredOn(token -> token.start() > from && token.start() < to
                    && List.of("method", "function", "module", "wildcard").contains(token.kind().name()))
                    .as("call tokens in the inactive branch").isEmpty();
            for (final String name : List.of("len", "max", "MAX", "u16")) {
                assertThat(fixture.analysis().hover(new FilePosition(fixture.file(), text.indexOf(name)),
                        Cancellation.none())).as(name).isNull();
            }
        }
    }

    /**
     * Requests the semantic tokens of the whole document.
     *
     * @param fixture the open fixture
     * @return the tokens
     */
    @NotNull
    private static List<HighlightToken> highlights(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().highlights(fixture.file(), null, Cancellation.none());
    }

    /**
     * Describes the token on the n-th occurrence of a text as {@code kind} plus {@code +modifier} names.
     *
     * @param tokens the tokens
     * @param text the document text
     * @param word the text whose start is looked up
     * @param occurrence the zero-based occurrence
     * @return the description, empty when no token starts there
     */
    @NotNull
    private static String on(@NotNull final List<HighlightToken> tokens, @NotNull final String text,
                             @NotNull final String word, final int occurrence) {
        int at = -1;
        for (int seen = 0; seen <= occurrence; seen++) {
            at = text.indexOf(word, at + 1);
        }
        final int start = at;
        assertThat(start).as("occurrence %d of %s", occurrence, word).isNotNegative();
        final List<String> found = new ArrayList<>();
        for (final HighlightToken token : tokens) {
            if (token.start() == start) {
                final StringBuilder one = new StringBuilder(token.kind().name());
                for (final HighlightModifier modifier : HighlightModifier.standard()) {
                    if (token.has(modifier)) {
                        one.append('+').append(modifier.name());
                    }
                }
                found.add(one.toString());
            }
        }
        return String.join(",", found);
    }
}
