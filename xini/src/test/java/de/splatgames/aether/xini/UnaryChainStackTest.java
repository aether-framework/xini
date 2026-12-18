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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a very long chain of prefix operators, which the parser reads iteratively and which therefore does
 * not count against the nesting limit, cannot exhaust the stack of a loading thread in a later phase.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnaryChainStackTest {

    @ParameterizedTest(name = "{0} chain of {1} on {2} bytes")
    @CsvSource({"!,10000,1048576", "- ,10000,1048576", "!,100000,1048576", "- ,100000,1048576",
            "!,10000,524288", "- ,10000,524288"})
    void aLongPrefixChainLoadsWithoutAnError(@NotNull final String operator, final int count, final long stack)
            throws InterruptedException {
        final String operand = operator.startsWith("!") ? "true" : "1";
        final String text = "#xini 1\n#scripts allow\n[s]\nk: int = 1\ncheck c = " + operator.repeat(count) + operand
                + "\n";
        final AtomicReference<Object> outcome = new AtomicReference<>("not finished");
        final Thread thread = new Thread(null, () -> {
            try {
                outcome.set(Xini.loader().scripts(ScriptPolicy.allow().build())
                        .tryLoad(XiniSource.text("app.xini", text)));
            } catch (final Throwable failure) {
                outcome.set(failure);
            }
        }, "unary-chain", stack);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);
        assertThat(outcome.get()).isInstanceOf(XiniLoadResult.class);
    }
}
