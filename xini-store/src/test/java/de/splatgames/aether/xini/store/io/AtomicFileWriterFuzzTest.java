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

package de.splatgames.aether.xini.store.io;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes atomic-write outcomes against independent content and cleanup invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AtomicFileWriterFuzzTest {

    /**
     * Target used by every generated scenario.
     */
    private static final Path TARGET = Path.of("/conf/app.ini").toAbsolutePath();

    /**
     * Prior bytes used to verify untouched outcomes.
     */
    private static final byte[] OLD = new byte[]{'o', 'l', 'd'};

    @FuzzTest
    @DisplayName("every generated write keeps content retry and cleanup invariants")
    void writeKeepsItsContract(@NotNull final byte[] data) throws Exception {
        final Scenario scenario = run(data);
        final MemoryFileStore memory = scenario.memory();
        final WriteOutcome outcome = scenario.outcome();
        final int retries = scenario.retries();
        final byte[] content = scenario.content();

        if (outcome.isWritten()) {
            assertThat(memory.bytes(TARGET)).containsExactly(content);
            final String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
            assertThat(outcome.fingerprint()).isEqualTo(new FileFingerprint(content.length, digest));
        }
        if (outcome.targetUntouched()) {
            assertThat(memory.bytes(TARGET)).containsExactly(OLD);
        }
        assertThat(memory.deleted()).allMatch(memory.created()::contains);
        assertThat(memory.paths()).contains(TARGET)
                .allMatch(path -> !path.getFileName().toString().startsWith(".xini-"));
        assertThat(memory.sleeps()).isEqualTo(List.of(10L, 50L, 250L, 1_000L, 1_000L, 1_000L, 1_000L,
                1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L)
                .subList(0, memory.sleeps().size()));
        assertThat(outcome.attempts()).isLessThanOrEqualTo(retries + 1);
    }

    @Test
    @DisplayName("committed seeds reach their named retry and fallback scenarios")
    void seedsReachTheirScenario() throws IOException {
        final Scenario plain = run(seed("plain"));
        final Scenario twice = run(seed("refused-twice"));
        final Scenario exhausted = run(seed("refused-out"));
        final Scenario sixteen = run(seed("refused-sixteen"));
        final Scenario notAtomic = run(seed("not-atomic"));
        final Scenario inPlace = run(seed("in-place"));
        final Scenario inPlaceFails = run(seed("in-place-fails"));
        final Scenario empty = run(seed("empty-content"));

        assertThat(plain.outcome().status()).isEqualTo(WriteOutcome.Status.WRITTEN);
        assertThat(twice.outcome()).extracting(WriteOutcome::status, WriteOutcome::attempts)
                .containsExactly(WriteOutcome.Status.WRITTEN, 3);
        assertThat(twice.memory().sleeps()).containsExactly(10L, 50L);
        assertThat(exhausted.outcome().failure()).isEqualTo(WriteOutcome.Failure.REPLACE_REFUSED);
        assertThat(sixteen.outcome()).extracting(WriteOutcome::status, WriteOutcome::attempts)
                .containsExactly(WriteOutcome.Status.WRITTEN, 8);
        assertThat(sixteen.memory().sleeps()).containsExactly(10L, 50L, 250L, 1_000L, 1_000L, 1_000L, 1_000L);
        assertThat(notAtomic.outcome().failure()).isEqualTo(WriteOutcome.Failure.ATOMIC_MOVE_UNSUPPORTED);
        assertThat(inPlace.outcome().status()).isEqualTo(WriteOutcome.Status.WRITTEN_IN_PLACE);
        assertThat(inPlaceFails.outcome().failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR);
        assertThat(empty.outcome().status()).isEqualTo(WriteOutcome.Status.WRITTEN_IN_PLACE);
        assertThat(empty.outcome().fingerprint()).isEqualTo(new FileFingerprint(0,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"));
    }

    /**
     * Loads one committed fuzz input without duplicating its bytes in the guard test.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws IOException if the committed resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "AtomicFileWriterFuzzTestInputs/writeKeepsItsContract/" + name;
        try (java.io.InputStream input = AtomicFileWriterFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing fuzz seed: " + name);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Runs one seed through the flag interpretation shared by seed replay and the fuzz target.
     *
     * @param data seed bytes
     * @return observed outcome and store effects
     */
    @NotNull
    private static Scenario run(@NotNull final byte[] data) {
        final int flags = data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]);
        final byte[] content = data.length == 0 ? new byte[0] : Arrays.copyOfRange(data, 1, data.length);
        final int refused = flags & 0x07;
        final boolean notAtomic = (flags & 0x08) != 0;
        final boolean fallback = (flags & 0x10) != 0;
        final boolean inPlaceFails = (flags & 0x20) != 0;
        final int retries = switch ((flags >>> 6) & 0x03) {
            case 0 -> 0;
            case 1 -> 1;
            case 2 -> 4;
            default -> 16;
        };
        final MemoryFileStore memory = new MemoryFileStore();
        memory.put(TARGET, OLD);
        final FaultyFileStore store = new FaultyFileStore(memory);
        if (refused > 0) {
            store.fail(FaultyFileStore.Op.REPLACE, refused, () -> new AccessDeniedException("target"));
        }
        if (notAtomic) {
            store.fail(FaultyFileStore.Op.REPLACE, 1,
                    () -> new AtomicMoveNotSupportedException("temp", "target", "not atomic"));
        }
        if (notAtomic && fallback && inPlaceFails) {
            store.pass(FaultyFileStore.Op.WRITE, 1).fail(FaultyFileStore.Op.WRITE, 1, IOException::new);
        }
        return new Scenario(AtomicFileWriter.of(store).withRetries(retries).withInPlaceFallback(fallback)
                .write(TARGET, content), memory, retries, content);
    }

    /**
     * Captures effects needed by both the fuzz invariant and the committed-seed guard.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scenario {

        /**
         * Completed writer outcome.
         */
        @NotNull
        private final WriteOutcome outcome;

        /**
         * Store that received the writer calls.
         */
        @NotNull
        private final MemoryFileStore memory;

        /**
         * Retry policy derived from the seed.
         */
        private final int retries;

        /**
         * Requested content bytes.
         */
        @NotNull
        private final byte[] content;

        /**
         * Captures one completed seed run.
         *
         * @param outcome completed writer outcome
         * @param memory store that received the writer calls
         * @param retries retry policy derived from the seed
         * @param content requested content bytes
         */
        private Scenario(@NotNull final WriteOutcome outcome, @NotNull final MemoryFileStore memory,
                         final int retries, @NotNull final byte[] content) {
            this.outcome = outcome;
            this.memory = memory;
            this.retries = retries;
            this.content = content;
        }

        /**
         * Returns the completed writer outcome.
         *
         * @return completed writer outcome
         */
        @NotNull
        private WriteOutcome outcome() {
            return this.outcome;
        }

        /**
         * Returns the store that received the writer calls.
         *
         * @return store effects
         */
        @NotNull
        private MemoryFileStore memory() {
            return this.memory;
        }

        /**
         * Returns the retry policy derived from the seed.
         *
         * @return retry policy
         */
        private int retries() {
            return this.retries;
        }

        /**
         * Returns the requested content bytes.
         *
         * @return requested content bytes
         */
        @NotNull
        private byte[] content() {
            return this.content;
        }
    }
}
