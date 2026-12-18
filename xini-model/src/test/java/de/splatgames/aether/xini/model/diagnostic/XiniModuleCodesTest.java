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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies named-file diagnostic declarations, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniModuleCodesTest {

    @Test
    @DisplayName("module codes match their lock range and explanations")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(
                XiniModuleCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniModuleCodes.codes"),
                new CodeRange(1_500, 1_503, "named files"));
    }

    @Test
    @DisplayName("module codes are declared in identifier order")
    void declaresCodesInOrder() {
        assertAll(
                () -> assertThat(XiniModuleCodes.values()).extracting(Enum::name).containsExactly(
                        "INVALID_MODULE_NAME", "RESERVED_MODULE_NAMESPACE", "DUPLICATE_MODULE_NAME",
                        "MODULE_NAMES_DIFFER_BY_CASE"),
                () -> assertThat(XiniModuleCodes.values()).extracting(XiniModuleCodes::id).containsExactly(
                        "XINI1500", "XINI1501", "XINI1502", "XINI1503"),
                () -> assertThat(XiniModuleCodes.values()).extracting(XiniModuleCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR),
                () -> assertThat(XiniModuleCodes.values()).extracting(XiniModuleCodes::summary).containsExactly(
                        "invalid module name", "module name in a reserved namespace",
                        "two files with the same module name", "module names that differ only by case"));
    }

    @Test
    @DisplayName("module codes share the XINI space without lint declarations")
    void metadataIsStable() {
        assertAll(
                () -> assertThat(XiniModuleCodes.INVALID_MODULE_NAME.space()).isSameAs(XiniCodeSpace.SPACE),
                () -> assertThat(XiniModuleCodes.INVALID_MODULE_NAME.lint()).isNull(),
                () -> assertThat(XiniModuleCodes.RESERVED_MODULE_NAMESPACE.lint()).isNull(),
                () -> assertThat(XiniModuleCodes.DUPLICATE_MODULE_NAME.lint()).isNull(),
                () -> assertThat(XiniModuleCodes.MODULE_NAMES_DIFFER_BY_CASE.lint()).isNull(),
                () -> assertThat(XiniModuleCodes.INVALID_MODULE_NAME).hasToString("XINI1500"));
    }

    @Test
    @DisplayName("every template renders typed arguments exactly")
    void templatesRenderLiterally() {
        assertAll(
                () -> assertThat(XiniModuleCodes.INVALID_MODULE_NAME.message(
                        Arg.code("text", "app-base"), Arg.text("reason", "a hyphen is not allowed"))
                        .toPlainString())
                        .isEqualTo("invalid module name `app-base`: a hyphen is not allowed"),
                () -> assertThat(XiniModuleCodes.RESERVED_MODULE_NAMESPACE.message().toPlainString())
                        .isEqualTo("module names in the namespace `xini` are reserved"),
                () -> assertThat(XiniModuleCodes.DUPLICATE_MODULE_NAME.message(
                        Arg.code("name", "app.base")).toPlainString())
                        .isEqualTo("two files are named `app.base`"),
                () -> assertThat(XiniModuleCodes.MODULE_NAMES_DIFFER_BY_CASE.message(
                        Arg.code("a", "app.Base"), Arg.code("b", "app.base")).toPlainString())
                        .isEqualTo("module names `app.Base` and `app.base` differ only by case"));
    }

    @Test
    @DisplayName("explanations show the representative failing input")
    void explanationsShowFailingInput() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniModuleCodes.INVALID_MODULE_NAME))
                        .contains("#module app-base"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniModuleCodes.RESERVED_MODULE_NAMESPACE))
                        .contains("#module xini.core"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniModuleCodes.DUPLICATE_MODULE_NAME))
                        .contains("#module app.base"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniModuleCodes.MODULE_NAMES_DIFFER_BY_CASE))
                        .contains("#module app.Base"));
    }

    @Test
    @DisplayName("explanations use visible ASCII and line feeds only")
    void explanationsUseVisibleAscii() {
        final StringBuilder explanations = new StringBuilder();
        for (final XiniModuleCodes code : XiniModuleCodes.values()) {
            explanations.append(XiniCodeSpace.SPACE.explanation(code));
        }
        assertThat(explanations.chars().boxed().toList())
                .allMatch(character -> character == '\n' || (character >= 0x20 && character <= 0x7E));
    }
}
