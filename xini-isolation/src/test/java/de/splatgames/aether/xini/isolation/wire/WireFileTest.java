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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies source metadata record invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WireFileTest {

    /**
     * Retains valid source metadata exactly.
     */
    @Test
    void retainsValidMetadata() {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        final WireFile file = new WireFile("0", resource, ScriptMode.ALLOW);

        assertThat(file.key()).isEqualTo("0");
        assertThat(file.resource()).isEqualTo(resource);
        assertThat(file.mode()).isEqualTo(ScriptMode.ALLOW);
    }

    /**
     * Hashes the mode by name and distinguishes separate source identities.
     */
    @Test
    void hashesModeByNameAndSourcesApart() {
        final WireFile first = new WireFile("0", ResourceId.parse("mem:/a.xini"), ScriptMode.ALLOW);
        final WireFile second = new WireFile("0", ResourceId.parse("mem:/b.xini"), ScriptMode.ALLOW);
        final int expected = Objects.hash(first.key(), first.resource(), first.mode().name());

        assertThat(first.hashCode()).isEqualTo(expected).isNotEqualTo(second.hashCode());
    }

    /**
     * Rejects empty, overlong and null components.
     */
    @Test
    void rejectsInvalidComponents() {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        assertThatIllegalArgumentException().isThrownBy(() -> new WireFile("", resource, ScriptMode.DENY));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WireFile("x".repeat(1_025), resource, ScriptMode.DENY));
        assertThatNullPointerException().isThrownBy(() -> new WireFile(null, resource, ScriptMode.DENY));
        assertThatNullPointerException().isThrownBy(() -> new WireFile("0", null, ScriptMode.DENY));
        assertThatNullPointerException().isThrownBy(() -> new WireFile("0", resource, null));
    }
}
