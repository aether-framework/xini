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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that an export observes cancellation at a bounded interval.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportCancellationTest {

    private static final int KEYS = 5_000;

    @NotNull
    private static XiniResolvedSnapshot snapshot() {
        final StringBuilder source = new StringBuilder("#xini 1\n");
        for (int index = 0; index < KEYS; index++) {
            source.append("k").append(index).append(" = ").append(index).append('\n');
        }
        return ExportFixtures.load(source.toString());
    }

    /**
     * A token that reports cancellation from the n-th poll on and counts its polls.
     */
    @NotNull
    private static Cancellation trippingAfter(final int polls, @NotNull final AtomicInteger counter) {
        return () -> counter.incrementAndGet() > polls;
    }

    @Test
    @DisplayName("a token that trips after a few polls stops both formats with CancelledException")
    void trippingTokenStopsTheExport() {
        final XiniResolvedSnapshot snapshot = snapshot();
        assertAll(
                () -> assertThatThrownBy(() -> XiniExporter.export(snapshot, ExportValues.NONE, XiniExport.json(),
                        trippingAfter(3, new AtomicInteger()))).isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> XiniExporter.export(snapshot, ExportValues.NONE,
                        XiniExport.flatXini(), trippingAfter(3, new AtomicInteger())))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("an already cancelled token stops the export before any work")
    void cancelledTokenStopsImmediately() {
        final AtomicInteger polls = new AtomicInteger();
        assertThatThrownBy(() -> XiniExporter.export(snapshot(), ExportValues.NONE, XiniExport.json(),
                trippingAfter(0, polls))).isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("the number of polls grows with the keys, at least one per 1,024 keys in every phase")
    void pollsGrowWithTheKeys() {
        final AtomicInteger polls = new AtomicInteger();
        XiniExporter.export(snapshot(), ExportValues.NONE, XiniExport.flatXini(), trippingAfter(Integer.MAX_VALUE,
                polls));
        assertThat(polls.get()).isGreaterThanOrEqualTo(KEYS / 1_024 * 3);
    }

    @Test
    @DisplayName("a token that is never cancelled lets the export finish")
    void noneFinishes() {
        assertThat(XiniExporter.export(snapshot(), ExportValues.NONE, XiniExport.json(), Cancellation.NONE)
                .isWritten()).isTrue();
    }
}
