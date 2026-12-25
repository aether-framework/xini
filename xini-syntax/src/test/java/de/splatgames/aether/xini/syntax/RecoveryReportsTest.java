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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a file in which a bracket was supplied keeps an error that no conditional branch turns down.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RecoveryReportsTest {

    /**
     * Checks an expression in a text that never closes, with parsed and with opaque scripts.
     *
     * @param structure how the script text is parsed
     */
    @ParameterizedTest
    @EnumSource(ScriptStructure.class)
    @DisplayName("an expression in a text without its bracket always leaves an error that counts")
    void interpolationWithoutItsBracket(@NotNull final ScriptStructure structure) {
        assertThat(counting(structure, "#xini 1\na = ${ \"\\{first \\{last}\" }\n")).isNotEmpty();
        assertThat(counting(structure, "#xini 1\na = ${ \"\\{first}\" }\n")).isEmpty();
    }

    /**
     * Checks forms that end before the next line of the file.
     *
     * @param source source without a closing bracket, in which {@code |} stands for a line break
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "a = [1|b = 2|",
            "a = {|  x = 1|[section]|k = 1|",
            "script {|  fn f() -> int {|    1|[section]|k = 1|",
            "script {|  fn f() -> int|    1|  }|}|k = 1|",
            "script {|  fn f() -> int {|    if true|      1|    }|  }|}|k = 1|",
            "script|  fn f() -> int { 1 }|}|k = 1|",
            "fn f() -> int|  1|}|k = 1|"
    })
    @DisplayName("a form that ends early always leaves an error that counts")
    void formsThatEndEarly(@NotNull final String source) {
        for (final ScriptStructure structure : ScriptStructure.values()) {
            assertThat(counting(structure, "#xini 1\n" + source.replace('|', '\n'))).as("%s", structure).isNotEmpty();
        }
    }

    /**
     * Checks that something forgotten at the end of a branch counts where it was noticed.
     */
    @Test
    @DisplayName("a body missing before a directive is noticed behind the branch")
    void bodyMissingAtTheEndOfABranch() {
        final String source = "#xini 1\n#scripts allow\n#if 1 == 2\nfn a() -> int\n#endif\n";
        final List<Diagnostic> errors = errors(ScriptStructure.STRUCTURED, source);

        assertThat(errors).hasSize(1);
        assertThat(errors.getFirst().anchorSpan()).isNotNull();
        assertThat(errors.getFirst().anchorSpan().end()).as("shown behind the header").isEqualTo(47);
        assertThat(MissingPieces.counts(errors.getFirst(), offset -> offset < 34 || offset >= 47)).isTrue();
        assertThat(MissingPieces.counts(errors.getFirst(), offset -> offset < 34)).isFalse();
    }

    /**
     * Checks that something forgotten can be shown where it was noticed, also when it stays an error everywhere.
     */
    @Test
    @DisplayName("something forgotten knows where it was noticed")
    void forgottenKnowsWhereItWasNoticed() {
        final String source = "#xini 1\n#scripts allow\nscript {\n  fn a() -> int {\n    let b = 1\n    b\n  }\n}\n";
        final Diagnostic error = errors(ScriptStructure.STRUCTURED, source).getFirst();
        final int noticed = source.indexOf("    b\n") + 4;

        assertThat(MissingPieces.whereNoticed(error).anchorSpan().start()).isEqualTo(noticed);
        assertThat(MissingPieces.whereNoticed(MissingPieces.kept(error)).anchorSpan().start()).isEqualTo(noticed);
        assertThat(MissingPieces.counts(MissingPieces.kept(error), offset -> false)).isTrue();
    }

    /**
     * Checks that directives inside a script that never closes are not reported one by one.
     */
    @Test
    @DisplayName("nothing behind the first swallowed directive of an unclosed script is reported")
    void consequencesOfASwallowedDirective() {
        final String source = "#xini 1\n#ifdef Y\nscript {\nfn a() -> int {\n#else\nk = ${ 41 + 1 }\n#endif\n";

        assertThat(errors(ScriptStructure.STRUCTURED, source)).allSatisfy(error ->
                assertThat(error.anchorSpan().start()).isLessThan(source.indexOf("#else")));
    }

    /**
     * Checks where something forgotten is marked in a file that mentions secret, and that whoever wants the end of the
     * line gets the mark of any other file.
     */
    @Test
    @DisplayName("in a file with a secret a forgotten sign is marked where noticed, and at the line end on request")
    void forgottenInAFileWithASecret() {
        final String open = "#xini 1\nscript {\n fn a() -> int {\n  let b = 1\n  b\n }\n}\n";
        final Diagnostic plain = errors(ScriptStructure.STRUCTURED, open).getFirst();
        final Diagnostic quiet = errors(ScriptStructure.STRUCTURED, open + "# secret\n").getFirst();

        assertThat(plain.anchorSpan().start()).isEqualTo(open.indexOf("1\n  b"));
        assertThat(quiet.anchorSpan().start()).isEqualTo(open.indexOf("b\n }"));
        assertThat(MissingPieces.atLineEnd(quiet).anchorSpan().start()).isEqualTo(plain.anchorSpan().start());
        assertThat(MissingPieces.atLineEnd(quiet).anchorSpan().end()).isEqualTo(plain.anchorSpan().end());
    }

    /**
     * Checks the same for a script whose text has an expression without its bracket.
     */
    @Test
    @DisplayName("an open expression in a text does not end the script around it")
    void swallowedDirectiveBehindAnOpenExpression() {
        final String source = "#xini 1\n#if 1 == 2\nscript {\n fn a() = \"\\{n \\{m}\";\n#else\nk = 1\n#endif\n";

        assertThat(errors(ScriptStructure.STRUCTURED, source)).isNotEmpty().allSatisfy(error ->
                assertThat(error.anchorSpan().start()).isLessThan(source.indexOf("#else")));
    }

    /**
     * Checks that many supplied brackets take linear time.
     */
    @Test
    @Timeout(60)
    @DisplayName("many expressions without their bracket are settled in linear time")
    void manySuppliedBrackets() {
        final String source = "#xini 1\n" + "a = ${ \"\\{x \\{y}\" }\n".repeat(20_000);

        assertThat(counting(ScriptStructure.OPAQUE, source)).isNotEmpty();
    }

    /**
     * Collects the errors that count although every offset is in a branch that is left out.
     *
     * @param structure how the script text is parsed
     * @param source text to parse
     * @return those errors
     */
    @NotNull
    private static List<Diagnostic> counting(@NotNull final ScriptStructure structure, @NotNull final String source) {
        return errors(structure, source).stream().filter(error -> MissingPieces.counts(error, offset -> false))
                .toList();
    }

    /**
     * Collects the errors of a parse.
     *
     * @param structure how the script text is parsed
     * @param source text to parse
     * @return errors in source order
     */
    @NotNull
    private static List<Diagnostic> errors(@NotNull final ScriptStructure structure, @NotNull final String source) {
        return XiniLanguage.xini(XiniParseOptions.defaults().withScriptStructure(structure))
                .parse(ParserSupport.unit(source)).diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() == Severity.ERROR).toList();
    }
}
