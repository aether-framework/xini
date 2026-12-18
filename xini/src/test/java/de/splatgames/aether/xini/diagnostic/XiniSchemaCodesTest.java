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

package de.splatgames.aether.xini.diagnostic;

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
 * Verifies schema diagnostic declarations, templates, lock data and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniSchemaCodesTest {

    @Test
    @DisplayName("Declarations agree with the committed active-code lock and explanation resources.")
    void matchesCommittedRangeAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniSchemaCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniSchemaCodes.codes"),
                new CodeRange(5_060, 5_063, "schema validation"));
    }

    @Test
    @DisplayName("Declaration order, identifiers, severities and summaries remain stable.")
    void declarationsRemainStable() {
        assertAll(
                () -> assertThat(XiniSchemaCodes.values()).containsExactly(
                        XiniSchemaCodes.KEY_MISSING, XiniSchemaCodes.WRONG_TYPE,
                        XiniSchemaCodes.CONSTRAINT_VIOLATED, XiniSchemaCodes.UNKNOWN_KEY),
                () -> assertThat(XiniSchemaCodes.values()).extracting(XiniSchemaCodes::id)
                        .containsExactly("XINI5060", "XINI5061", "XINI5062", "XINI5063"),
                () -> assertThat(XiniSchemaCodes.values()).extracting(XiniSchemaCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING),
                () -> assertThat(XiniSchemaCodes.values()).extracting(code -> code.spec().summary())
                        .containsExactly("required key missing from the configuration",
                                "key with another type than the schema declares",
                                "value that violates a constraint of the schema",
                                "key the schema does not declare"));
    }

    @Test
    @DisplayName("Every template renders typed sample arguments without embedded placeholder quoting.")
    void templatesRenderLiteralArguments() {
        assertAll(
                () -> assertThat(XiniSchemaCodes.KEY_MISSING.message(
                        Arg.code("key", "a.b")).toPlainString())
                        .isEqualTo("required key `a.b` is missing"),
                () -> assertThat(XiniSchemaCodes.WRONG_TYPE.message(
                        Arg.code("key", "a.b"), Arg.text("expected", "int")).toPlainString())
                        .isEqualTo("`a.b` cannot be read as int"),
                () -> assertThat(XiniSchemaCodes.CONSTRAINT_VIOLATED.message(
                        Arg.code("key", "a.b"), Arg.text("rule", "be positive")).toPlainString())
                        .isEqualTo("`a.b` must be positive"),
                () -> assertThat(XiniSchemaCodes.UNKNOWN_KEY.message(
                        Arg.code("key", "a.b")).toPlainString())
                        .isEqualTo("unknown key `a.b`"));
    }

    @Test
    @DisplayName("Every schema code resolves its bundled explanation through the shared code space.")
    void explanationsAreBundled() {
        for (final XiniSchemaCodes code : XiniSchemaCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id());
        }
    }
}
