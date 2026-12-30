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
 * Verifies the stable declarations of the documentation diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniDocSyntaxCodesTest {

    @Test
    @DisplayName("documentation codes match their lock file and allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniDocSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniDocSyntaxCodes.codes"),
                new CodeRange(100, 199, "documentation comments"));
    }

    @Test
    @DisplayName("documentation diagnostics have stable ids, summaries and explanations")
    void declaresDiagnostics() {
        assertThat(XiniDocSyntaxCodes.values()).extracting(XiniDocSyntaxCodes::id)
                .containsExactly("XINI0100", "XINI0101", "XINI0102", "XINI0103");
        assertThat(XiniDocSyntaxCodes.values()).extracting(XiniDocSyntaxCodes::defaultSeverity)
                .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING);
        assertThat(XiniDocSyntaxCodes.values()).extracting(XiniDocSyntaxCodes::summary)
                .containsExactly("doc comment without a declaration", "file doc outside the header",
                        "doc comment before several units on one line",
                        "doc comment in script code without a target");
        assertThat(XiniDocSyntaxCodes.SHARED_DOC_LINE.message(Arg.code("name", "km")).toPlainString())
                .isEqualTo("a doc comment documents one member, and `km` shares its line");
        for (final XiniDocSyntaxCodes code : XiniDocSyntaxCodes.values()) {
            assertThat(code).hasToString(code.id());
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id() + "\n");
        }
    }
}
