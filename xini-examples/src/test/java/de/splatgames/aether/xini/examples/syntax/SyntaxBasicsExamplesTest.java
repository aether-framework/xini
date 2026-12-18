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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled syntax examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxBasicsExamplesTest {

    @Test
    @DisplayName("the limits example changes only its selected limits")
    void limitsExampleIsExecutable() {
        final SyntaxLimits limits = SyntaxBasicsExamples.syntaxLimits();
        assertAll(
                () -> assertEquals(200_000, limits.maxTokens()),
                () -> assertEquals(64, limits.maxNesting()));
    }

    @Test
    @DisplayName("the kind example handles modifiers ordinary kinds and foreign kinds")
    void kindExampleIsExhaustive() {
        final SyntaxKind foreign = KindRegistry.create().register("foreign", "TOKEN", KindSpec.token());
        assertAll(
                () -> assertEquals("modifier", SyntaxBasicsExamples.kindSwitch(XiniKind.VOLATILE.kind())),
                () -> assertEquals("other", SyntaxBasicsExamples.kindSwitch(XiniKind.EQUALS.kind())),
                () -> assertEquals("foreign", SyntaxBasicsExamples.kindSwitch(foreign)));
    }

    @Test
    @DisplayName("the explanation example loads the bundled Markdown")
    void explanationExampleLoadsResource() {
        final String explanation = SyntaxBasicsExamples.explainCode();
        assertNotNull(explanation);
        assertTrue(explanation.startsWith("# XINI0022\n"));
    }
}
