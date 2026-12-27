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
package de.splatgames.aether.xini.model.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the declarations of the documentation check and their explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniDocCodesTest {

    @Test
    @DisplayName("documentation codes match their lock file range and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniDocCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniDocCodes.codes"),
                new CodeRange(120, 128, "documentation check"));
    }

    @Test
    @DisplayName("the enum declares nine codes in id order with their severities")
    void declaresNineCodes() {
        assertAll(
                () -> assertThat(XiniDocCodes.values()).extracting(XiniDocCodes::id).containsExactly(
                        "XINI0120", "XINI0121", "XINI0122", "XINI0123", "XINI0124", "XINI0125", "XINI0126",
                        "XINI0127", "XINI0128"),
                () -> assertThat(XiniDocCodes.values()).extracting(XiniDocCodes::defaultSeverity).containsExactly(
                        Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.WARNING,
                        Severity.WARNING, Severity.WARNING, Severity.ERROR, Severity.WARNING),
                () -> assertThat(XiniDocCodes.values()).allSatisfy(code -> assertAll(
                        () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                        () -> assertThat(code).hasToString(code.id()))));
    }

    @Test
    @DisplayName("the lints carry their names and default levels and the rest are no lints")
    void lintsAreSpecified() {
        assertAll(
                () -> assertLint(XiniDocCodes.BROKEN_LINK, "broken-doc-link", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.AMBIGUOUS_LINK, "ambiguous-doc-link", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.PRIVATE_LINK, "private-doc-link", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.UNKNOWN_TAG, "unknown-doc-tag", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.INVALID_TAG, "invalid-doc-tag", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.BROKEN_EXAMPLE, "broken-doc-example", LintLevel.WARN),
                () -> assertLint(XiniDocCodes.MISSING_DOCS, "missing-docs", LintLevel.ALLOW),
                () -> assertThat(XiniDocCodes.LIMIT.lint()).isNull(),
                () -> assertThat(XiniDocCodes.SECRET_IN_DOC.lint()).isNull());
    }

    @Test
    @DisplayName("templates render their arguments exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniDocCodes.BROKEN_LINK.message(Arg.code("target", "server.prot"))
                        .toPlainString()).isEqualTo("unresolved link `server.prot`"),
                () -> assertThat(XiniDocCodes.AMBIGUOUS_LINK.message(Arg.code("target", "app.db"),
                        Arg.text("kinds", "a module and a section")).toPlainString())
                        .isEqualTo("`app.db` names a module and a section"),
                () -> assertThat(XiniDocCodes.UNKNOWN_TAG.message(Arg.text("kind", "tag"),
                        Arg.code("name", "@returns")).toPlainString()).isEqualTo("unknown tag `@returns`"),
                () -> assertThat(XiniDocCodes.INVALID_TAG.message(Arg.code("tag", "@since"),
                        Arg.text("detail", "is given twice")).toPlainString()).isEqualTo("`@since` is given twice"),
                () -> assertThat(XiniDocCodes.BROKEN_EXAMPLE.message(Arg.text("n", "1"),
                        Arg.code("target", "port"), Arg.text("detail", "is no file")).toPlainString())
                        .isEqualTo("example 1 of `port` is no file"),
                () -> assertThat(XiniDocCodes.LIMIT.message(Arg.code("target", "port"),
                        Arg.text("limit", "64 tags")).toPlainString())
                        .isEqualTo("the documentation of `port` exceeds 64 tags"),
                () -> assertThat(XiniDocCodes.SECRET_IN_DOC.message(Arg.code("path", "db.password"))
                        .toPlainString()).isEqualTo("the documentation contains the value of secret key `db.password`"),
                () -> assertThat(XiniDocCodes.MISSING_DOCS.message(Arg.code("member", "Ticks")).toPlainString())
                        .isEqualTo("`Ticks` has no documentation"));
    }

    /**
     * Asserts the lint metadata of one code.
     *
     * @param code the code
     * @param name expected lint name
     * @param level expected default level
     */
    private static void assertLint(@NotNull final XiniDocCodes code, @NotNull final String name,
                                   @NotNull final LintLevel level) {
        assertThat(code.lint()).isNotNull();
        assertThat(code.lint().name()).isEqualTo(name);
        assertThat(code.lint().defaultLevel()).isEqualTo(level);
    }
}
