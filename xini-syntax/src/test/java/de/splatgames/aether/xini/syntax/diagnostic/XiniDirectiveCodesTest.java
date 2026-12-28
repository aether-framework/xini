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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive diagnostic declarations and their lock file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniDirectiveCodesTest {

    @Test
    @DisplayName("directive codes match their lock file and allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniDirectiveCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniDirectiveCodes.codes"),
                new CodeRange(200, 249, "header and directive recognition"));
    }

    @Test
    @DisplayName("directive diagnostics have stable declarations and messages")
    void declaresDirectiveDiagnostics() {
        assertAll(
                () -> assertThat(XiniDirectiveCodes.values()).extracting(XiniDirectiveCodes::id)
                        .containsExactly("XINI0210", "XINI0211", "XINI0212", "XINI0220", "XINI0221", "XINI0230",
                                "XINI0240", "XINI0242", "XINI0223", "XINI0224", "XINI0225", "XINI0226", "XINI0227",
                                "XINI0228", "XINI0229"),
                () -> assertThat(XiniDirectiveCodes.values()).extracting(XiniDirectiveCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR,
                                Severity.ERROR),
                () -> assertThat(XiniDirectiveCodes.values()).extracting(XiniDirectiveCodes::summary)
                        .containsExactly("header directive in the body",
                                "unconditional directive in a conditional group", "directive given twice",
                                "malformed directive", "reserved directive name",
                                "comment that looks like a directive", "unknown script mode",
                                "directive that XINI does not have", "unknown feature",
                                "`#feature` line for another release line", "feature requested at the wrong stage",
                                "withdrawn or removed feature", "`#feature` line for a stable feature",
                                "feature that is not enabled", "too many `#feature` lines"),
                () -> assertThat(XiniDirectiveCodes.values())
                        .allSatisfy(code -> assertThat(code).hasToString(code.id())),
                () -> assertThat(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.lint().name()).isEqualTo("directive-near-miss"),
                () -> assertThat(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.lint().defaultLevel())
                        .isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniDirectiveCodes.STABLE_FEATURE.lint().name()).isEqualTo("stable-feature"),
                () -> assertThat(XiniDirectiveCodes.STABLE_FEATURE.lint().defaultLevel()).isEqualTo(LintLevel.WARN),
                () -> assertThat(XiniDirectiveCodes.MISPLACED_DIRECTIVE.message(Arg.code("name", "#include"))
                        .toPlainString())
                        .isEqualTo("`#include` must stand in the header, before the first section or key"),
                () -> assertThat(XiniDirectiveCodes.NOT_A_XINI_DIRECTIVE.message(Arg.code("name", "#pragma"))
                        .toPlainString()).isEqualTo("`#pragma` is not a XINI directive"),
                () -> assertThat(XiniDirectiveCodes.DIRECTIVE_IN_GROUP.message(Arg.code("name", "#module"))
                        .toPlainString()).isEqualTo("`#module` must not stand inside a conditional group"),
                () -> assertThat(XiniDirectiveCodes.REPEATED_DIRECTIVE.message(Arg.code("name", "#module"))
                        .toPlainString()).isEqualTo("`#module` is given twice in this file"),
                () -> assertThat(XiniDirectiveCodes.MALFORMED_DIRECTIVE.message(
                        Arg.code("name", "#include"), Arg.text("reason", "expected a quoted path")).toPlainString())
                        .isEqualTo("`#include` is not written correctly: expected a quoted path"),
                () -> assertThat(XiniDirectiveCodes.RESERVED_DIRECTIVE.message(Arg.code("name", "#pragma"))
                        .toPlainString()).isEqualTo("`#pragma` is reserved and has no function in language version 1"),
                () -> assertThat(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.message(
                        Arg.code("name", "#include")).toPlainString())
                        .isEqualTo("this line is a comment; did you mean the directive `#include`?"),
                () -> assertThat(XiniDirectiveCodes.FEATURE_NOT_ENABLED.message(Arg.code("form", "1nmi"),
                        Arg.text("stage", "preview"), Arg.code("name", "units.nautical")).toPlainString())
                        .isEqualTo("`1nmi` needs preview feature `units.nautical`, which is not enabled for this file"),
                () -> assertThat(XiniDirectiveCodes.TOO_MANY_FEATURES.message().toPlainString())
                        .isEqualTo("more than 32 `#feature` lines in one file"),
                () -> assertThat(XiniDirectiveCodes.UNKNOWN_SCRIPT_MODE.message(
                        Arg.code("word", "maybe")).toPlainString())
                        .isEqualTo("unknown script mode `maybe`; expected `deny`, `text` or `allow`"));
    }

    @Test
    @DisplayName("every directive explanation has its heading and literal failing sample")
    void explanationsHaveHeadingsAndSamples() {
        for (final XiniDirectiveCodes code : XiniDirectiveCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id() + "\n");
        }
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.MISPLACED_DIRECTIVE))
                        .contains("```text\n[server]\nport = 8080\n#include 'base.xini'\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.REPEATED_DIRECTIVE))
                        .contains("```text\n#module app.base\n#module app.core\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.MALFORMED_DIRECTIVE))
                        .contains("```text\n#include base.xini\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.RESERVED_DIRECTIVE))
                        .contains("```text\n#strict\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.NOT_A_XINI_DIRECTIVE))
                        .contains("```text\n#pragma once\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS))
                        .contains("```text\n#includes 'base.xini'\n```"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniDirectiveCodes.UNKNOWN_SCRIPT_MODE))
                        .contains("```text\n#scripts maybe\n```"));
    }
}
