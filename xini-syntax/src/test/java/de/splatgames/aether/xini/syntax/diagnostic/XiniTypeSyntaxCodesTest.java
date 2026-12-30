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

/**
 * Verifies type-syntax diagnostic declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniTypeSyntaxCodesTest {

    @Test
    @DisplayName("type syntax codes match their lock file and allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniTypeSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniTypeSyntaxCodes.codes"),
                new CodeRange(1100, 1199, "types and conversion"));
    }

    @Test
    @DisplayName("malformed type has its stable declaration and rendering")
    void declaresMalformedType() {
        final XiniTypeSyntaxCodes code = XiniTypeSyntaxCodes.MALFORMED_TYPE;

        assertThat(code.id()).isEqualTo("XINI1101");
        assertThat(code.defaultSeverity()).isEqualTo(Severity.ERROR);
        assertThat(code.summary()).isEqualTo("malformed type");
        assertThat(code.message(Arg.text("problem", "a type name is missing here")).toPlainString())
                .isEqualTo("a type name is missing here");
        assertThat(code.lint()).isNull();
        assertThat(code.toString()).isEqualTo("XINI1101");
    }

    @Test
    @DisplayName("unit declaration codes have stable declarations and renderings")
    void declaresUnitDiagnostics() {
        final XiniTypeSyntaxCodes malformed = XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION;
        final XiniTypeSyntaxCodes misplaced = XiniTypeSyntaxCodes.UNIT_DECLARATION_AFTER_SECTION;

        assertThat(malformed.id()).isEqualTo("XINI1120");
        assertThat(malformed.defaultSeverity()).isEqualTo(Severity.ERROR);
        assertThat(malformed.summary()).isEqualTo("malformed unit declaration");
        assertThat(malformed.message(Arg.text("expected", "`{`")).toPlainString())
                .isEqualTo("this `unit` is not written correctly; expected `{`");
        assertThat(malformed.lint()).isNull();
        assertThat(misplaced.id()).isEqualTo("XINI1131");
        assertThat(misplaced.defaultSeverity()).isEqualTo(Severity.ERROR);
        assertThat(misplaced.summary()).isEqualTo("misplaced unit declaration");
        assertThat(misplaced.message().toPlainString())
                .isEqualTo("a unit declaration must stand before the first section");
        assertThat(misplaced.lint()).isNull();
    }
}
