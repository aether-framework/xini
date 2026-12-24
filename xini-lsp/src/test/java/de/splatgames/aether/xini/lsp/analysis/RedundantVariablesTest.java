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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies where the editor tells that a local variable is redundant.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class RedundantVariablesTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/own.xini";

    /**
     * The header of a file with scripts.
     */
    private static final String HEADER = "#xini 1.1\n#scripts allow\n";

    /**
     * The hint at a variable {@code x}.
     */
    private static final String X = "x: local variable `x` is redundant";

    @Test
    @DisplayName("a value that the next statement returns has one weak hint at its name")
    void returnedAtOnce() {
        assertThat(hints("#xini 1.1\n#scripts allow\nscript {\n    pub fn reward(kills: int) -> int {\n"
                + "        let coins = kills * 25;\n        return coins;\n    }\n}\n"))
                .containsExactly("coins: local variable `coins` is redundant");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "let x = a * 2; x",
            "let x = a * 2; return x",
            "let x = a * 2;\n\n    return   x ;",
            "let mut x = a * 2; x",
            "let x = one(a); return x;",
            "let y = a * 2; let x = y + y; x",
            "let x: int = one(a); x",
            "let x: int = a + 1; x",
            "let x: int = 1 + a; x",
            "let x: int = -a; x",
            "let x: int = 5; x",
            "let x = 5; x",
            "// the total\n    let x = a * 2;\n    x",
            "let x = one(\n        // inside the value\n        a\n    );\n    x",
            "if a > 1 { let x = a * 2; x } else { 1 }",
            "if a > 1 { let x = a * 2; return x; } 1",
            "match a { 1 => { let x = a * 2; x }, _ => 1 }",
            "for i in 0..a { let x = i * 2; return x; } 1",
            "let f = |b: int| { let x = b * 2; x }; f(a)",
            "let x = if a > 1 { 1 } else { 2 }; x",
            "let x = (a + 1) * 2; x"})
    @DisplayName("the end of every kind of block counts")
    void everyBlock(@NotNull final String body) {
        assertThat(hints(HEADER + "script {\nfn one(a: int) -> int = a;\npub fn f(a: int) -> int {\n    "
                + body + "\n}\npub fn g() -> int = one(1);\n}\n")).containsExactly(X);
    }

    @Test
    @DisplayName("a script at a key counts, also where the scripts of the file do not run")
    void keys() {
        assertThat(hints(HEADER + "a = 2\nb = ${ let x = self.a * 2; x }\n")).containsExactly(X);
        assertThat(hints("#xini 1.1\n#scripts deny\nscript {\npub fn f(a: int) -> int { let x = a * 2; x }\n}\n"))
                .containsExactly(X);
        assertThat(hints("#xini 1.1\nscript {\npub fn f(a: int) -> int { let x = a * 2; x }\n}\n"))
                .containsExactly(X);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "let mut x = a; x = x + 1; x",
            "let mut x = a; x += 1; return x;",
            "let x = a; x + 1",
            "let x = a; let y = x + 1; y + x",
            "let x = a; let y = 1; x + y",
            "let x = a; one(1); x",
            "let (x, _) = (a, 1); x",
            "let x = a; // why\n    x",
            "let x = a;\n    // why\n    x",
            "let x = a; /* why */ x",
            "let x /* why */ = a; x",
            "let x = a; x // why",
            "let x = a; return x; // why",
            "let x = a; return /* why */ x;",
            "let x = a; (x)",
            "let x = a; if x > 1 { return x; } 1"})
    @DisplayName("a variable that does more, or that has a comment beside it, has none")
    void more(@NotNull final String body) {
        assertThat(hints(HEADER + "script {\nfn one(a: int) -> int = a;\npub fn f(a: int) -> int {\n    " + body
                + "\n}\npub fn g() -> int = one(1);\n}\n")).isEmpty();
    }

    @Test
    @DisplayName("a type that decides the type of the value has none")
    void types() {
        assertThat(hints(function("-> long", "let x: long = 5; x"))).isEmpty();
        assertThat(hints(function("-> double", "let x: double = 5.0; return x;"))).isEmpty();
        assertThat(hints(function("-> int?", "let x: int? = None; x"))).isEmpty();
        assertThat(hints(function("-> List<long>", "let x: List<long> = [1, 2]; x"))).isEmpty();
        assertThat(hints(function("-> long", "let x: long = 5 * 2; x"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "let x: long = [1, 2][0]; x",
            "let x: long = (1, 2).0; x",
            "let x: long = [\"a\": 1][\"a\"]; x",
            "let x: List<long> = [[1]][0]; x",
            "let x: long = ([1, 2])[0]; x",
            "let x: long = [max(1, 2)][0]; x",
            "let x: float = [1.5][0]; x",
            "let x: long = [1][0] + 1; x",
            "let x: long = -[1][0]; x"})
    @DisplayName("a type that decides the type of what a value is taken from has none")
    void reached(@NotNull final String body) {
        assertThat(hints(HEADER + "k = ${ " + body + " }\n")).isEmpty();
    }

    @Test
    @DisplayName("a value taken from something with a type of its own has one, also with a written type")
    void taken() {
        assertThat(hints(HEADER + "script {\nstruct Pt { x: int }\npub fn f(all: List<int>) -> int {\n"
                + "if all[0] > 1 { let x: int = all[1]; x } else { let x: int = Pt { x: 1 }.x; x }\n}\n}\n"))
                .containsExactly(X, X);
    }

    @Test
    @DisplayName("a name in a string has none")
    void strings() {
        assertThat(hints(function("-> string", "let x = 5; \"${x}\""))).isEmpty();
        assertThat(hints(function("-> string", "let x = 5; return \"n: ${x}\";"))).isEmpty();
    }

    @Test
    @DisplayName("a script in a branch that is not taken has none")
    void branches() {
        assertThat(hints(HEADER + "#if false\na = ${ let x = 5; x }\n#endif\n")).isEmpty();
        assertThat(hints(HEADER + "#if false\na = 1\n#else\na = ${ let x = 5; x }\n#endif\n")).containsExactly(X);
    }

    @Test
    @DisplayName("a file with an error has none")
    void errors() {
        assertThat(hints(HEADER + "a: int = \"no\"\nscript {\npub fn f(a: int) -> int { let x = a * 2; x }\n}\n",
                true)).isEmpty();
        assertThat(hints(function("-> int", "let x = nothing(1); x"), true)).isEmpty();
    }

    /**
     * Writes a file with one function.
     *
     * @param result the result type with its arrow
     * @param body the statements
     * @return the file
     */
    @NotNull
    private static String function(@NotNull final String result, @NotNull final String body) {
        return HEADER + "script {\npub fn f() " + result + " {\n" + body + "\n}\n}\n";
    }

    /**
     * Returns the hints of a file without an error, each of which has its change.
     *
     * @param text the file
     * @return the marked text and the message of each hint, in the order of the file
     */
    @NotNull
    private static List<String> hints(@NotNull final String text) {
        return hints(text, false);
    }

    /**
     * Returns the hints of a file, each of which has its change.
     *
     * @param text the file
     * @param errors whether the file has an error on purpose
     * @return the marked text and the message of each hint, in the order of the file
     */
    @NotNull
    private static List<String> hints(@NotNull final String text, final boolean errors) {
        final List<String> found = new ArrayList<>();
        boolean isBroken = false;
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text, XiniLanguageFeatures.create(),
                new MapFileLoader())) {
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                final String message = item.diagnostic().message().toPlainString();
                final boolean isError = item.diagnostic().severity() == Severity.ERROR;
                isBroken |= isError;
                assertThat(isError && !errors).as(message).isFalse();
                if ("XINI7206".equals(String.valueOf(item.diagnostic().code()))) {
                    assertThat(item.diagnostic().severity()).isEqualTo(Severity.HINT);
                    found.add(text.substring(item.range().start(), item.range().end()) + ": " + message);
                }
            }
            final CodeActionRequest request = CodeActionRequest.of(fixture.file(), TextRange.of(0, text.length()))
                    .withOnly(Set.of(CodeActionKind.QUICK_FIX));
            assertThat(fixture.analysis().codeActions(request, Cancellation.NONE).stream()
                    .filter(action -> action.title().equals("Inline variable"))).as("the changes for %s", found)
                    .hasSameSizeAs(found);
        }
        assertThat(isBroken).isEqualTo(errors);
        return found;
    }
}
