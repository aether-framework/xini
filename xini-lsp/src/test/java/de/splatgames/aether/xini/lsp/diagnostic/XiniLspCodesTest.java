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

package de.splatgames.aether.xini.lsp.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the language-server diagnostic declarations, their lock allocation and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniLspCodesTest {

    @Test
    @DisplayName("language-server codes match their locked allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniLspCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniLspCodes.codes"),
                new CodeRange(7200, 7206, "language server"));
    }

    @Test
    @DisplayName("declarations have stable identifiers, severities and summaries")
    void declaresStableMetadata() {
        assertAll(
                () -> assertThat(XiniLspCodes.values()).extracting(XiniLspCodes::id)
                        .containsExactly("XINI7200", "XINI7201", "XINI7202", "XINI7203", "XINI7204",
                                "XINI7205", "XINI7206"),
                () -> assertThat(XiniLspCodes.values()).extracting(XiniLspCodes::defaultSeverity)
                        .containsExactly(Severity.HINT, Severity.INFO, Severity.HINT, Severity.ERROR,
                                Severity.WARNING, Severity.HINT, Severity.HINT),
                () -> assertThat(XiniLspCodes.values()).extracting(XiniLspCodes::summary)
                        .containsExactly("inactive conditional branch", "diagnostics omitted", "unused name",
                                "problem in a source file of the standard library",
                                "documentation link without a declaration",
                                "name that the standard library has too", "redundant local variable"),
                () -> assertThat(XiniLspCodes.values()).allSatisfy(code -> {
                    assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE);
                    assertThat(code.lint()).isNull();
                    assertThat(code).hasToString(code.id());
                }));
    }

    @Test
    @DisplayName("every template renders as its fixed text")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniLspCodes.INACTIVE_BRANCH.message().toPlainString())
                        .isEqualTo("this branch is inactive under the current symbols"),
                () -> assertThat(XiniLspCodes.DIAGNOSTICS_OMITTED.message(Arg.number("count", 500)).toPlainString())
                        .isEqualTo("diagnostics of this check not shown: 500"),
                () -> assertThat(XiniLspCodes.UNUSED_NAME.message(Arg.text("what", "function `f`")).toPlainString())
                        .isEqualTo("function `f` is never used"),
                () -> assertThat(XiniLspCodes.LIBRARY_SOURCE_PROBLEM.message(Arg.text("problem", "a fixed text"))
                        .toPlainString()).isEqualTo("a fixed text"),
                () -> assertThat(XiniLspCodes.LIBRARY_LINK_UNRESOLVED.message(Arg.text("link", "List::nope"))
                        .toPlainString()).isEqualTo("no declaration is named List::nope"),
                () -> assertThat(XiniLspCodes.ALSO_IN_PRELUDE.message(Arg.code("name", "List"),
                        Arg.code("prelude", "xini.prelude"), Arg.text("version", "1.0"),
                        Arg.code("path", "xini.prelude::List")).toPlainString())
                        .isEqualTo("`List` is also in `xini.prelude` since XINI 1.0; `xini.prelude::List` is the one "
                                + "of the library"),
                () -> assertThat(XiniLspCodes.REDUNDANT_VARIABLE.message(Arg.code("name", "coins")).toPlainString())
                        .isEqualTo("local variable `coins` is redundant"));
    }

    @Test
    @DisplayName("every code has its explanation")
    void codesAreExplained() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.INACTIVE_BRANCH))
                        .startsWith("# XINI7200"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.DIAGNOSTICS_OMITTED))
                        .startsWith("# XINI7201"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.UNUSED_NAME))
                        .startsWith("# XINI7202"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.LIBRARY_SOURCE_PROBLEM))
                        .startsWith("# XINI7203"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.LIBRARY_LINK_UNRESOLVED))
                        .startsWith("# XINI7204"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.ALSO_IN_PRELUDE))
                        .startsWith("# XINI7205"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniLspCodes.REDUNDANT_VARIABLE))
                        .startsWith("# XINI7206"));
    }
}
