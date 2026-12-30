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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the line between struct fields and locals: a name that binds or reads a local is a {@code variable}, a struct
 * field's name is a {@code field}, and a key read through {@code self} or {@code root} of the configuration is a
 * {@code property}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class FieldAndBindingTokenTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The zone rules of the owner's playground: a danger enum, a zone struct with its method, a description that
     * matches the danger, and keys that read the configuration through {@code self} and {@code root}.
     */
    private static final String RULES = "#xini 1\n#scripts allow\n"
            + "[gameplay]\nmatch_length: int = 600\n"
            + "[rules]\npvp_capacity: int = 10\nzone_capacity: int = 40\n"
            + "script {\n"
            + "    enum Danger { Safe, Contested { hearts: int }, Deadly(string) }\n"
            + "    struct Zone { pvp: boolean, max_health: int }\n"
            + "    impl Zone {\n"
            + "        fn danger(self) -> Danger {\n"
            + "            let hearts = self.max_health / 2;\n"
            + "            if !self.pvp {\n"
            + "                Danger::Safe\n"
            + "            } else if hearts < 8 {\n"
            + "                Danger::Deadly(\"only \\{hearts} hearts\")\n"
            + "            } else {\n"
            + "                Danger::Contested { hearts }\n"
            + "            }\n"
            + "        }\n"
            + "    }\n"
            + "    fn describe(danger: Danger) -> string {\n"
            + "        match danger {\n"
            + "            Danger::Safe => \"safe\",\n"
            + "            Danger::Contested { hearts } => \"contested, \\{hearts} hearts\",\n"
            + "            Danger::Deadly(why) => \"deadly, \\{why}\",\n"
            + "        }\n"
            + "    }\n"
            + "    fn renamed(danger: Danger) -> int {\n"
            + "        match danger { Danger::Contested { hearts: h } => h, _ => 0 }\n"
            + "    }\n"
            + "}\n"
            + "banner: int = ${ self.pvp_capacity + self.zone_capacity - self.pvp_capacity }\n"
            + "intermission: int = ${ root.gameplay.match_length / 60 }\n";

    /**
     * Verifies the shorthand binding of a struct variant and the binding of a tuple variant, where declared and used.
     */
    @Test
    @DisplayName("the shorthand { hearts } and the tuple binding why declare locals")
    void shorthandAndTupleBindings() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, RULES)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, RULES, "hearts } =>", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, RULES, "hearts} hearts\",", 0)).isEqualTo("variable");
            assertThat(on(tokens, RULES, "why)", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, RULES, "why}", 0)).isEqualTo("variable");
        }
    }

    /**
     * Verifies that the long form names a field and binds a local.
     */
    @Test
    @DisplayName("in { hearts: h } hearts is a field and h is a local")
    void longFormBinding() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, RULES)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, RULES, "hearts: h", 0)).isEqualTo("field");
            assertThat(on(tokens, RULES, "h }", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, RULES, "h, _", 0)).isEqualTo("variable");
        }
    }

    /**
     * Verifies that a field has a token of its own where the struct or the enum declares it and where a method reads
     * it through {@code self}, and that a shorthand literal reads the local of its name.
     */
    @Test
    @DisplayName("fields have their own token, a shorthand literal has the one of the local")
    void fieldsHaveTheirOwnToken() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, RULES)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, RULES, "hearts: int", 0)).isEqualTo("field+declaration");
            assertThat(on(tokens, RULES, "pvp: boolean", 0)).isEqualTo("field+declaration");
            assertThat(on(tokens, RULES, "max_health: int", 0)).isEqualTo("field+declaration");
            assertThat(on(tokens, RULES, "max_health / 2", 0)).isEqualTo("field");
            assertThat(on(tokens, RULES, "pvp {", 0)).isEqualTo("field");
            assertThat(on(tokens, RULES, "hearts }\n            }", 0)).isEqualTo("variable");
        }
    }

    /**
     * Verifies that a computed key reads keys of the configuration through {@code self} and {@code root}.
     */
    @Test
    @DisplayName("self and root of a computed key read keys")
    void configurationReads() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, RULES)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, RULES, "pvp_capacity +", 0)).isEqualTo("property");
            assertThat(on(tokens, RULES, "zone_capacity -", 0)).isEqualTo("property");
            assertThat(on(tokens, RULES, "pvp_capacity }", 0)).isEqualTo("property");
            assertThat(on(tokens, RULES, "match_length / 60", 0)).isEqualTo("property");
        }
    }

    /**
     * Verifies plain struct patterns, a rest pattern and a nested pattern, and a literal whose field is named.
     */
    @Test
    @DisplayName("struct patterns bind locals in shorthand, rest and nested forms")
    void structPatterns() {
        final String text = "#xini 1\n#scripts allow\nscript {\n"
                + "    struct P { x: int, y: int }\n"
                + "    struct W { inner: P, n: int }\n"
                + "    fn sum(p: P) -> int { let P { x, y } = p; x + y }\n"
                + "    fn first(p: P) -> int { match p { P { x, .. } => x } }\n"
                + "    fn deep(w: W) -> int { match w { W { inner: P { y: q, .. }, n } => q + n } }\n"
                + "    fn make() -> P { P { x: 1, y: 2 } }\n"
                + "    fn read(p: P) -> int { p.x }\n"
                + "}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "x, y }", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "y }", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "x + y", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "x, .. }", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "x } }\n    fn deep", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "inner: P {", 0)).isEqualTo("field");
            assertThat(on(tokens, text, "y: q", 0)).isEqualTo("field");
            assertThat(on(tokens, text, "q, ..", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "n } =>", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "q + n", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "x: 1", 0)).isEqualTo("field");
            assertThat(on(tokens, text, "y: 2", 0)).isEqualTo("field");
            assertThat(on(tokens, text, "x }\n}", 0)).isEqualTo("field");
        }
    }

    /**
     * Verifies that every name a function binds itself is a local, also when it changes or shadows a parameter, and
     * that only the parameters are parameters.
     */
    @Test
    @DisplayName("let, let mut, for, closures, patterns and templates use the colour of locals")
    void localsOfEveryKind() {
        final String text = "#xini 1\n#scripts allow\nscript {\n"
                + "    fn f(n: int) -> string {\n"
                + "        let mut n = n;\n"
                + "        n += 1;\n"
                + "        for step in 0..3 { n += step; }\n"
                + "        let sums = [1, 2].map(|part| { let twice = part * 2; twice + n });\n"
                + "        match sums.first() { Some(first) => \"\\{first} of \\{n}\", _ => \"\" }\n"
                + "    }\n}\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.none())
                    .stream().filter(one -> one.diagnostic().severity() == Severity.ERROR)).isEmpty();
            final List<HighlightToken> tokens = highlights(fixture);
            assertThat(on(tokens, text, "n: int", 0)).isEqualTo("parameter+declaration");
            assertThat(on(tokens, text, "n = n;", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "n;", 0)).isEqualTo("parameter");
            assertThat(on(tokens, text, "n += 1", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "step in", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "n += step", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "step; }", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "part|", 0)).isEqualTo("parameter+declaration");
            assertThat(on(tokens, text, "twice =", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "twice + n", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "first) =>", 0)).isEqualTo("variable+declaration");
            assertThat(on(tokens, text, "first} of", 0)).isEqualTo("variable");
            assertThat(on(tokens, text, "n}\"", 0)).isEqualTo("variable");
        }
    }

    /**
     * Verifies that a declaration without a name leaves the other tokens of the document alone.
     */
    @Test
    @DisplayName("a let or a for without a name does not stop the tokens")
    void namelessBindings() {
        for (final String nameless : List.of("let _ = n;", "let = n;", "for _ in 0..n { }", "for _ in [n] { }")) {
            final String text = "#xini 1\n#scripts allow\nscript {\n    fn f(n: int) -> int { " + nameless
                    + " n }\n}\n";
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                final List<HighlightToken> tokens = highlights(fixture);
                assertThat(on(tokens, text, "f(", 0)).as(nameless).isEqualTo("function+declaration");
                assertThat(on(tokens, text, "n: int", 0)).as(nameless).isEqualTo("parameter+declaration");
            }
        }
    }

    /**
     * Verifies that no binding token lies in an inactive branch.
     */
    @Test
    @DisplayName("no binding token lies in an inactive branch")
    void noTokenInInactiveBranch() {
        final String text = "#xini 1\n#scripts allow\n#if false\nscript { struct P { x: int } "
                + "fn f(p: P) -> int { match p { P { x } => x } } }\n#endif\nc = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final int from = text.indexOf("#if false");
            final int to = text.indexOf("#endif");
            assertThat(highlights(fixture)).filteredOn(token -> token.start() > from && token.start() < to
                    && List.of("variable", "parameter").contains(token.kind().name()))
                    .as("binding tokens in the inactive branch").isEmpty();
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
