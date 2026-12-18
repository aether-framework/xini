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
package de.splatgames.aether.xini.model.modifier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable modifier catalogue and its disjoint semantic classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniModifierTest {

    @Test
    @DisplayName("modifier order and keywords equal the language catalogue")
    void exposesCatalogueOrder() {
        assertThat(XiniModifier.values()).extracting(XiniModifier::keyword).containsExactly(
                "read-only", "volatile", "secret", "final", "open", "override", "deprecated", "required",
                "local");
    }

    @Test
    @DisplayName("every modifier belongs to exactly one semantic class")
    void hasOneSemanticClass() {
        for (final XiniModifier modifier : XiniModifier.values()) {
            final int classes = (modifier.isProtective() ? 1 : 0) + (modifier.isOverrideControl() ? 1 : 0)
                    + (modifier.isDefinition() ? 1 : 0);
            assertThat(classes).as(modifier.name()).isEqualTo(1);
        }
    }
}
