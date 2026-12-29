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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A chain of operations leans to the left as deep as it has operators; comparing, hashing and printing it must not take
 * one stack frame per operator.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class HirExprChainTest {

    /**
     * Source unit range of every node.
     */
    private static final Span SPAN = Span.of(0, 0, 1);

    /**
     * Builds a sum.
     *
     * @param first the leftmost operand
     * @return a sum of 100 000 operands
     */
    @NotNull
    private static HirExpr sum(final int first) {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        HirExpr sum = new HirExpr.Literal(XiniValue.of(first), CheckType.INT, SPAN);
        for (int index = 1; index < 100_000; index++) {
            sum = new HirExpr.Binary(BinaryOperator.ADD, sum, one, CheckType.INT, SPAN);
        }
        return sum;
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aLongChainIsComparedHashedAndPrintedOnASmallStack() throws InterruptedException {
        final AtomicReference<Object> outcome = new AtomicReference<>("not finished");
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(sum(1)).isEqualTo(sum(1)).hasSameHashCodeAs(sum(1)).isNotEqualTo(sum(2));
                assertThat(sum(1).toString()).startsWith("Binary[operator=ADD, left=Binary[").endsWith("]");
                outcome.set("fine");
            } catch (final Throwable failure) {
                outcome.set(failure);
            }
        }, "chain", 524_288L);
        thread.setDaemon(true);
        thread.start();
        thread.join(30_000L);
        assertThat(outcome.get()).isEqualTo("fine");
    }
}
