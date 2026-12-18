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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the cause of a failed host function reaches the failure the host sees, and that a secret script drops
 * it together with every trace of its type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrapCauseTest {

    /**
     * Text of the cause; it must never show in a failure.
     */
    @NotNull
    private static final String MARKER = "marker-cause-51";

    /**
     * Script that calls the host function {@code f} once.
     */
    @NotNull
    private static final String CALLING = "extern fn f() -> int; fn t() -> int { host::f() }";

    @Test
    @DisplayName("the exception of a host function is the cause of an open failure; a secret failure shows none of it")
    void keepsTheCause() {
        final IllegalStateException cause = new IllegalStateException(MARKER);
        final TestProgram program = new TestProgram()
                .key("open", TestProgram.hosted(CALLING, false))
                .key("hidden", TestProgram.hosted(CALLING, true));
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("f", FunctionResultType.of(XiniType.INT)), _ -> {
                    throw cause;
                }).build();

        final ExecutionResponse response;
        try (InProcessExecutor executor = InProcessExecutor.create(program, policy)) {
            response = executor.execute(evaluate("open", "hidden"));
        }
        final ScriptFailure open = failure(response.outcome(0));
        final ScriptFailure hidden = failure(response.outcome(1));

        assertThat(open.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(open.message())
                .isEqualTo("host function `host::f` failed: it threw java.lang.IllegalStateException");
        assertThat(open.cause()).isSameAs(cause);
        assertThat(open.causeType()).isEqualTo("java.lang.IllegalStateException");
        assertThat(open.isRedacted()).isFalse();
        assertThat(hidden.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(hidden.cause()).isNull();
        assertThat(hidden.causeType()).isEqualTo("java.lang.IllegalStateException");
        assertThat(hidden.message()).isEqualTo("host function failed");
        assertThat(hidden.withCause(cause).cause()).isNull();
        assertThat(texts(hidden)).noneMatch(text -> text.contains("IllegalStateException"));
        for (final ScriptFailure failure : List.of(open, hidden)) {
            assertThat(texts(failure)).noneMatch(text -> text.contains(MARKER));
        }
    }

    /**
     * Collects every text a failure shows.
     *
     * @param failure failure
     * @return its texts
     */
    @NotNull
    private static List<String> texts(@NotNull final ScriptFailure failure) {
        final List<String> texts = new ArrayList<>(List.of(failure.toString(), failure.message(),
                failure.diagnostic().toString(), failure.guestStack().toString()));
        failure.diagnostic().notes().forEach(note -> texts.add(note.message().toPlainString()));
        return texts;
    }
}
