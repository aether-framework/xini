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

package de.splatgames.aether.xini.store.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies value semantics of literal spelling outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpellingTest {

    /**
     * Computes the result hash from stable enum and text values.
     */
    @Test
    void hashCodeDoesNotUseEnumIdentity() {
        final Spelling spelling = new Spelling(SpellingStyle.CANONICAL, "5");
        assertThat(spelling.hashCode()).isEqualTo(31 * SpellingStyle.CANONICAL.name().hashCode() + "5".hashCode());
    }
}
