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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the stable conditional syntax diagnostic declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniPreprocessSyntaxCodesTest {

    @Test
    @DisplayName("preprocessor syntax codes match their lock file and allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniPreprocessSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniPreprocessSyntaxCodes.codes"),
                new CodeRange(1_700, 1_739, "preprocessor"));
    }

    @Test
    @DisplayName("preprocessor syntax diagnostics have stable ids and explanations")
    void declaresDiagnostics() {
        assertAll(
                () -> assertThat(XiniPreprocessSyntaxCodes.values()).extracting(XiniPreprocessSyntaxCodes::id)
                        .containsExactly("XINI1710", "XINI1711", "XINI1712", "XINI1713", "XINI1714", "XINI1715",
                                "XINI1717", "XINI1720", "XINI1725"),
                () -> assertThat(XiniPreprocessSyntaxCodes.values())
                        .extracting(XiniPreprocessSyntaxCodes::defaultSeverity).containsOnly(Severity.ERROR),
                () -> assertThat(XiniPreprocessSyntaxCodes.values())
                        .extracting(XiniPreprocessSyntaxCodes::summary)
                        .containsExactly("conditional directive without an opener",
                                "conditional branch after the else branch", "conditional group is not closed",
                                "conditional groups nested too deeply",
                                "conditional directive without its argument", "entry in an undetermined section",
                                "conditional directive between brackets", "invalid condition",
                        "condition nested too deeply"),
                () -> assertThat(XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER
                        .message(Arg.code("name", "#endif")).toPlainString())
                        .isEqualTo("`#endif` without a matching `#if`"),
                () -> assertThat(XiniPreprocessSyntaxCodes.MISSING_CONDITION
                        .message(Arg.code("name", "#if"), Arg.text("what", "condition")).toPlainString())
                        .isEqualTo("`#if` needs a condition"),
                () -> assertThat(XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP
                        .message(Arg.number("limit", 64)).toPlainString())
                        .isEqualTo("conditional groups nested deeper than 64"),
                () -> assertThat(XiniPreprocessSyntaxCodes.INVALID_CONDITION
                        .message(Arg.text("reason", "unexpected character `$`")).toPlainString())
                        .isEqualTo("this condition is not valid: unexpected character `$`"));
        for (final XiniPreprocessSyntaxCodes code : XiniPreprocessSyntaxCodes.values()) {
            assertThat(code).hasToString(code.id());
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id() + "\n");
        }
    }

    @Test
    @DisplayName("preprocessor diagnostic explanations retain literal failing samples")
    void explanationsHaveSamples() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.DIRECTIVE_IN_GROUP))
                        .contains("```text\n#if FEATURE\n#module app.core\n#endif\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER))
                        .contains("```text\n#else\nvalue = 1\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.BRANCH_AFTER_ELSE))
                        .contains("```text\n#if A\n#else\n#elif B\n#endif\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.UNCLOSED_GROUP))
                        .contains("```text\n#if enabled\nkey = 1\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP))
                        .contains("```text\n#if A\n#if B\n#endif\n#endif\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.MISSING_CONDITION))
                        .contains("```text\n#if\nkey = 1\n#endif\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.UNDETERMINED_SECTION))
                        .contains("```text\n#if A\n[server]\n#endif\nworkers = 4\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.DIRECTIVE_IN_VALUE))
                        .contains("```text\nports = [\n  80,\n#if debug\n  8080,\n#endif\n]\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.INVALID_CONDITION))
                        .contains("```text\n#if a < b == c\n#endif\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniPreprocessSyntaxCodes.CONDITION_TOO_DEEP))
                        .contains("```text\n#if (((A)))\n#endif\n```"));
    }
}
