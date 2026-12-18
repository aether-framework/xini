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

package de.splatgames.aether.xini.runtime.diagnostic;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the report of a refused call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NestingLimitExceededTest {

    @Test
    @DisplayName("the report holds limit and guest stack, and only the limit is in its message")
    void reportsTheLimit() {
        final ExecutionContext context = ExecutionContext.create();
        context.enterCall(new GuestCallSite("marker", null));
        final GuestStackTrace stack = context.captureStackTrace();
        final NestingLimitExceeded stop = new NestingLimitExceeded(12L, stack);

        assertThat(stop.limit()).isEqualTo(12L);
        assertThat(stop.guestStack()).isSameAs(stack);
        assertThat(stop).hasMessage("the active calls of a script nest deeper than 12 levels");
        assertThat(stop.getStackTrace()).isEmpty();
        assertThat(new NestingLimitExceeded(0L, stack).limit()).isZero();
    }

    @Test
    @DisplayName("a missing stack and a negative limit are refused")
    void refusesWrongArguments() {
        assertThatNullPointerException().isThrownBy(() -> new NestingLimitExceeded(1L, null)).withMessage("stack");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new NestingLimitExceeded(-1L, GuestStackTrace.empty()));
    }

    @Test
    @DisplayName("serialization keeps the limit and drops the guest stack")
    void serializes() throws Exception {
        final ExecutionContext context = ExecutionContext.create();
        context.enterCall(new GuestCallSite("marker", null));
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(new NestingLimitExceeded(12L, context.captureStackTrace()));
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            final NestingLimitExceeded restored = (NestingLimitExceeded) input.readObject();

            assertThat(restored.limit()).isEqualTo(12L);
            assertThat(restored.guestStack()).isSameAs(GuestStackTrace.empty());
            assertThat(restored).hasMessage("the active calls of a script nest deeper than 12 levels");
        }
    }
}
