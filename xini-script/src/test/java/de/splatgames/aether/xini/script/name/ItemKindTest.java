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

package de.splatgames.aether.xini.script.name;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the namespace, phrase, and visibility contract of item kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ItemKindTest {
    @Test
    @DisplayName("item kinds map to their literal namespace phrases")
    void mapsNamespacesAndPhrases() {
        assertThat(ItemKind.values()).extracting(ItemKind::namespace)
                .containsExactly(XiniNamespace.VALUE, XiniNamespace.VALUE, XiniNamespace.TYPE, XiniNamespace.TYPE,
                        XiniNamespace.TYPE, XiniNamespace.EXTERN, XiniNamespace.EXTERN, XiniNamespace.TYPE);
        assertThat(ItemKind.values()).extracting(ItemKind::phrase)
                .containsExactly("function", "constant", "struct", "enum", "type alias", "host function",
                        "capability", "quantity type");
    }

    @Test
    @DisplayName("only ordinary declarations may be public")
    void identifiesPublicKinds() {
        assertThat(ItemKind.values()).extracting(ItemKind::mayBePublic)
                .containsExactly(true, true, true, true, true, false, false, true);
    }
}
