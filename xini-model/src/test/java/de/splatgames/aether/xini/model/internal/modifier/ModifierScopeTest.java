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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies modifier inheritance facts collected before entry reading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierScopeTest {

    @Test
    @DisplayName("observing a secret modifier records the need for masking even without a readable path")
    void recordsSecretMentionBeforePathDecoding() {
        final ModifierScope.Builder builder = ModifierScope.builder();
        final ModifierSet secret = ModifierSet.empty().with(XiniModifier.SECRET, Span.of(SourceId.of(0), 0, 6));

        builder.observe(secret);

        assertThat(builder.build().mentionsSecret()).isTrue();
    }

    @Test
    @DisplayName("a 1024-segment section header folds iteratively without stack growth")
    void foldsTheMaximumDepthPrefixWithoutRecursion() {
        final String[] segments = new String[XiniPath.MAX_LENGTH];
        for (int index = 0; index < segments.length; index++) {
            segments[index] = "s" + index;
        }
        final XiniPath path = XiniPath.of(segments);
        final ModifierSet secret = ModifierSet.empty().with(XiniModifier.SECRET, Span.of(SourceId.of(0), 0, 6));
        final ModifierScope.Builder builder = ModifierScope.builder();

        builder.header(path, secret);
        final ModifierScope scope = builder.build();

        assertThat(scope.inheritedBy(path).contains(XiniModifier.SECRET)).isTrue();
    }
}
