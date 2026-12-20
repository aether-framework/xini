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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies modifier diagnostic declarations and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniModifierCodesTest {

    @Test
    @DisplayName("modifier codes match their lock file ranges and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniModifierCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniModifierCodes.codes"),
                new CodeRange(1302, 1304, "modifier conflicts and applicability"),
                new CodeRange(1306, 1306, "secret keys beside open sections"),
                new CodeRange(1310, 1312, "required declarations and deprecation"),
                new CodeRange(1315, 1316, "override lint and incompatible modifiers"),
                new CodeRange(1319, 1319, "required declaration types"));
    }

    @Test
    @DisplayName("the enum declares errors and override warnings in identifier order")
    void declaresCodesInOrder() {
        assertAll(
                () -> assertThat(XiniModifierCodes.values()).extracting(XiniModifierCodes::id).containsExactly(
                        "XINI1302", "XINI1303", "XINI1304", "XINI1306", "XINI1310", "XINI1311",
                        "XINI1312", "XINI1315", "XINI1316", "XINI1319"),
                () -> assertThat(XiniModifierCodes.DEPRECATED_OVERRIDE.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniModifierCodes.IMPLICIT_OVERRIDE.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniModifierCodes.IMPLICIT_OVERRIDE.lint()).satisfies(lint -> assertAll(
                        () -> assertThat(lint.name()).isEqualTo("implicit-override"),
                        () -> assertThat(lint.defaultLevel()).isEqualTo(LintLevel.ALLOW))),
                () -> assertThat(XiniModifierCodes.SECRET_KEY_OPEN_SECTION.spec().defaultSeverity())
                        .isEqualTo(Severity.WARNING),
                () -> assertThat(XiniModifierCodes.SECRET_KEY_OPEN_SECTION.lint()).satisfies(lint -> assertAll(
                        () -> assertThat(lint.name()).isEqualTo("secret-key-section"),
                        () -> assertThat(lint.defaultLevel()).isEqualTo(LintLevel.WARN))),
                () -> assertThat(XiniModifierCodes.values()).filteredOn(
                        code -> code != XiniModifierCodes.IMPLICIT_OVERRIDE
                                && code != XiniModifierCodes.SECRET_KEY_OPEN_SECTION)
                        .allMatch(code -> code.lint() == null));
    }

    @Test
    @DisplayName("modifier templates render typed arguments exactly")
    void rendersTemplates() {
        assertAll(
                () -> assertThat(XiniModifierCodes.VOLATILE_READ_ONLY.message(
                        Arg.text("target", "section")).toPlainString())
                        .isEqualTo("`volatile` has no effect on a read-only section"),
                () -> assertThat(XiniModifierCodes.NOT_APPLICABLE.message(
                        Arg.code("name", "secret"), Arg.text("kind", "function")).toPlainString())
                        .isEqualTo("`secret` cannot be applied to function"),
                () -> assertThat(XiniModifierCodes.REQUIRED_UNFULFILLED.message(
                        Arg.code("path", "port")).toPlainString())
                        .isEqualTo("required key `port` has no value"),
                () -> assertThat(XiniModifierCodes.DEPRECATED_OVERRIDE.message(
                        Arg.code("path", "port"), Arg.text("message", "use network.port")).toPlainString())
                        .isEqualTo("`port` is deprecated: use network.port"),
                () -> assertThat(XiniModifierCodes.IMPLICIT_OVERRIDE.message(
                        Arg.code("path", "port")).toPlainString())
                        .isEqualTo("`port` overrides a definition without `override`"),
                () -> assertThat(XiniModifierCodes.INCOMPATIBLE_MODIFIERS.message(
                        Arg.code("a", "required"), Arg.code("b", "local")).toPlainString())
                        .isEqualTo("`required` and `local` cannot be combined"));
    }

    @Test
    @DisplayName("every modifier explanation starts with its identifier")
    void explanationsArePresent() {
        for (final XiniModifierCodes code : XiniModifierCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id()).contains("```text\n");
        }
    }
}
