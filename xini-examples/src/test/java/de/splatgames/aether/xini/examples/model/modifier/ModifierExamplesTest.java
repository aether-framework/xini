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
package de.splatgames.aether.xini.examples.model.modifier;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled modifier documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierExamplesTest {

    @Test
    @DisplayName("modifier keyword example observes source spelling and category")
    void modifierKeyword() {
        assertTrue(ModifierExamples.modifierKeyword());
    }

    @Test
    @DisplayName("modifier set examples retain members and source sites")
    void modifierSets() {
        final Span header = Span.of(SourceId.of(0), 0, 1);
        final Span entry = Span.of(SourceId.of(0), 1, 2);

        assertEquals(Set.of(XiniModifier.READ_ONLY, XiniModifier.SECRET),
                ModifierExamples.modifierSetUnion(header, entry));
        assertTrue(ModifierExamples.modifierSetSites(header));
    }

    @Test
    @DisplayName("open-target example distinguishes target categories")
    void openTargets() {
        assertTrue(ModifierExamples.openTargetKinds());
    }

    @Test
    @DisplayName("secret entry example masks an untyped value view")
    void secretEntryIsMasked() {
        assertTrue(ModifierExamples.secretEntryIsMasked());
    }

    @Test
    @DisplayName("modifier diagnostic example finds its bundled explanation")
    void explainModifierCode() {
        assertTrue(ModifierExamples.explainModifierCode());
    }
}
