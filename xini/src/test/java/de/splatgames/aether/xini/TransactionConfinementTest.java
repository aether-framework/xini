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

import de.splatgames.aether.xini.edit.XiniTransaction;
import de.splatgames.aether.xini.live.XiniLiveSection;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that transaction views remain confined to their owner callback thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class TransactionConfinementTest {

    @Test
    @DisplayName("another thread cannot read or write an open transaction")
    void anotherThreadCannotReadOrWriteAnOpenTransaction() {
        final XiniConfig config = Xini.parse("#xini 1\nk = 1\n");

        config.edit(transaction -> {
            final CompletableFuture<Throwable> read = CompletableFuture.supplyAsync(() -> failureOf(
                    () -> transaction.getInt("k")));
            final CompletableFuture<Throwable> write = CompletableFuture.supplyAsync(() -> failureOf(
                    () -> transaction.set("k", 2)));
            final Throwable readFailure;
            final Throwable writeFailure;
            try {
                readFailure = read.get(60L, TimeUnit.SECONDS);
                writeFailure = write.get(60L, TimeUnit.SECONDS);
            } catch (final Exception failure) {
                throw new AssertionError("transaction confinement worker did not complete", failure);
            }
            assertAll(
                    () -> assertThat(readFailure).isInstanceOf(IllegalStateException.class)
                            .hasMessage("the transaction is confined to its edit callback"),
                    () -> assertThat(writeFailure).isInstanceOf(IllegalStateException.class)
                            .hasMessage("the transaction is confined to its edit callback"));
        });
    }

    @Test
    @DisplayName("a leaked transaction and its section still format")
    void aLeakedTransactionAndItsSectionStillFormat() {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nk = 1\n");
        final AtomicReference<XiniTransaction> leakedTransaction = new AtomicReference<>();
        final AtomicReference<XiniLiveSection> leakedSection = new AtomicReference<>();

        config.edit(transaction -> {
            leakedTransaction.set(transaction);
            leakedSection.set(transaction.section("s"));
        });

        assertAll(
                () -> assertThat(leakedTransaction.get().toString()).startsWith("XiniTransaction["),
                () -> assertThat(leakedSection.get().toString()).startsWith("XiniSection["));
    }

    /**
     * Runs one action and returns its failure.
     *
     * @param action action expected to fail
     * @return thrown failure
     */
    @NotNull
    private static Throwable failureOf(@NotNull final Runnable action) {
        try {
            action.run();
        } catch (final Throwable failure) {
            return failure;
        }
        throw new AssertionError("action completed without the expected confinement failure");
    }
}
