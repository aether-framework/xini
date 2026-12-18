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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies that the random view of one run stops drawing from the shared stream once the run has ended.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunRandomTest {

    @Test
    @DisplayName("a view draws from its source until it is closed, and never again afterwards")
    void stopsDrawingWhenClosed() {
        final GuestRandom shared = GuestRandom.seeded(7L);
        final long first = GuestRandom.seeded(7L).nextLong();
        final RunRandom view = new RunRandom(shared);

        assertThat(view.nextLong()).isEqualTo(first);
        view.close();

        assertThatIllegalStateException().isThrownBy(view::nextLong);
        assertThatIllegalStateException().isThrownBy(() -> view.nextInt(5));
        assertThatIllegalStateException().isThrownBy(view::nextDouble);
        final GuestRandom reference = GuestRandom.seeded(7L);
        reference.nextLong();
        assertThat(shared.nextLong()).as("the stream stands where the view left it").isEqualTo(reference.nextLong());
    }
}
